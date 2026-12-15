// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import dev.po4yka.pact.core.ffi.VaultSession
import dev.po4yka.pact.core.ffi.VaultStatus
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The label exists only in memory while the vault screen is unlocked. */
internal data class VaultUiState(
    val entry: VaultEntry? = null,
    val checking: Boolean = false,
    val status: VaultStatus? = null,
    val busy: Boolean = false,
    val seedVerified: Boolean = false,
    val error: PactErrorCategory? = null,
    val needsReconciliation: Boolean = false,
)

/** The activity calls the lifecycle methods synchronously on its main thread. */
@HiltViewModel
class VaultViewModel
@Inject
constructor(@param:FfiDispatcher private val dispatcher: CoroutineDispatcher) : ViewModel() {
    private var factory: (() -> VaultSession)? = null
    private var session: VaultSession? = null
    private var generation = Any()
    /** Only a successful read of the current snapshot settles an earlier commit. */
    private var lastVerified = Any()
    private val state = MutableStateFlow(VaultUiState())
    internal val uiState = state.asStateFlow()

    fun enterForeground(createSession: () -> VaultSession) {
        factory = createSession
    }

    fun leaveForeground() {
        factory = null
        lock()
    }

    fun lock() {
        generation = Any()
        state.value =
            VaultUiState(
                error = state.value.error,
                needsReconciliation = state.value.needsReconciliation,
            )
        val old = session
        session = null
        try {
            old?.lockVault()
        } catch (failure: PactCoreException) {
            report(failure.category)
        }
    }

    private fun report(category: PactErrorCategory) {
        state.value =
            state.value.copy(
                error = category,
                needsReconciliation =
                    state.value.needsReconciliation ||
                        category == PactErrorCategory.OUTCOME_UNKNOWN,
            )
    }

    internal fun checkEntry() {
        val current = state.value
        if (current.checking || current.busy || current.status != null) return
        launchOperation(checking = true) { handle ->
            val entry = handle.entry()
            if (state.value.needsReconciliation && entry != VaultEntry.UNLOCK) {
                throw PactCoreException(PactErrorCategory.OUTCOME_UNKNOWN)
            }
            state.value.copy(entry = entry, checking = false)
        }
    }

    internal fun create() {
        if (!state.value.needsReconciliation) run { createVault() }
    }

    internal fun unlock() = run { unlockVault() }

    internal fun save(label: String) = run { setVaultLabel(label) }

    internal fun rotate() = run { rotateDek() }

    internal fun rotateRecipient(reviewed: VaultStatus) {
        if (state.value.status === reviewed) run { rotateRecipientSeed() }
    }

    internal fun verifySeed() = run(verify = true) { verifyRecipientSeed() }

    private fun run(verify: Boolean = false, operation: suspend VaultSession.() -> VaultStatus) {
        launchOperation(checking = false) { handle ->
            VaultUiState(status = handle.operation(), seedVerified = verify)
        }
    }

    private fun launchOperation(
        checking: Boolean,
        operation: suspend (VaultSession) -> VaultUiState,
    ) {
        val create = factory ?: return
        if (state.value.busy || state.value.checking) return
        val expected = generation
        val observed = lastVerified
        state.value =
            state.value.copy(
                busy = !checking,
                checking = checking,
                entry = null,
                error = null,
                seedVerified = false,
            )
        viewModelScope.launch {
            try {
                if (generation !== expected) return@launch
                val current = session ?: withContext(dispatcher) { create() }
                if (generation !== expected) {
                    current.lockVault()
                    return@launch
                }
                session = current
                val updated = operation(current)
                if (generation === expected) {
                    if (!checking) lastVerified = Any()
                    state.value = updated
                }
            } catch (failure: PactCoreException) {
                if (generation === expected) {
                    lock()
                    report(failure.category)
                } else if (
                    failure.category == PactErrorCategory.OUTCOME_UNKNOWN &&
                        lastVerified === observed
                ) {
                    state.value = state.value.copy(needsReconciliation = true)
                }
            }
        }
    }

    override fun onCleared() {
        leaveForeground()
    }
}
