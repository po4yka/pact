// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.po4yka.pact.core.ffi.FfiDispatcher
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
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
    val status: VaultStatus? = null,
    val busy: Boolean = false,
    val seedVerified: Boolean = false,
    val error: PactErrorCategory? = null,
)

/** The activity calls the lifecycle methods synchronously on its main thread. */
@HiltViewModel
class VaultViewModel
@Inject
constructor(@param:FfiDispatcher private val dispatcher: CoroutineDispatcher) : ViewModel() {
    private var factory: (() -> VaultSession)? = null
    private var session: VaultSession? = null
    private var generation = Any()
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
        state.value = VaultUiState(error = state.value.error)
        val old = session
        session = null
        try {
            old?.lockVault()
        } catch (failure: PactCoreException) {
            state.value = VaultUiState(error = failure.category)
        }
    }

    internal fun create() = run { createVault() }

    internal fun unlock() = run { unlockVault() }

    internal fun save(label: String) = run { setVaultLabel(label) }

    internal fun rotate() = run { rotateDek() }

    internal fun rotateRecipient(reviewed: VaultStatus) {
        if (state.value.status === reviewed) run { rotateRecipientSeed() }
    }

    internal fun verifySeed() = run(verify = true) { verifyRecipientSeed() }

    private fun run(verify: Boolean = false, operation: suspend VaultSession.() -> VaultStatus) {
        val create = factory ?: return
        if (state.value.busy) return
        val expected = generation
        state.value = state.value.copy(busy = true, error = null, seedVerified = false)
        viewModelScope.launch {
            try {
                if (generation !== expected) return@launch
                val current = session ?: withContext(dispatcher) { create() }
                if (generation !== expected) {
                    current.lockVault()
                    return@launch
                }
                session = current
                val status = current.operation()
                if (generation === expected) {
                    state.value = VaultUiState(status = status, seedVerified = verify)
                }
            } catch (failure: PactCoreException) {
                if (generation === expected) {
                    lock()
                    state.value = VaultUiState(error = failure.category)
                }
            }
        }
    }

    override fun onCleared() {
        leaveForeground()
    }
}
