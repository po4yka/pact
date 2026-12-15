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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class VaultOperation {
    CHECK,
    CREATE,
    RESUME,
    UNLOCK,
    SAVE,
    ROTATE_DATA,
    VERIFY,
    ROTATE_RECIPIENT,
}

internal enum class VaultFeedback {
    CONFIRM,
    REJECT,
}

/** The label exists only in memory while the vault screen is unlocked. */
internal data class VaultUiState(
    val entry: VaultEntry? = null,
    val operation: VaultOperation? = null,
    val status: VaultStatus? = null,
    val completed: VaultOperation? = null,
    val error: PactErrorCategory? = null,
    val needsReconciliation: Boolean = false,
    val reconciled: Boolean = false,
    val cancelledWhileOpen: Boolean = false,
) {
    val checking: Boolean
        get() = operation == VaultOperation.CHECK

    val busy: Boolean
        get() = operation != null && !checking
}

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
    // This preference is process-local. It must never be written to disk.
    private val haptics = MutableStateFlow(true)
    val hapticsEnabled = haptics.asStateFlow()

    internal fun setHapticsEnabled(enabled: Boolean) {
        haptics.value = enabled
    }

    private val feedback = MutableSharedFlow<VaultFeedback>(extraBufferCapacity = 1)
    internal val feedbackEvents = feedback.asSharedFlow()

    /** Scope drafts to an open session, even if two snapshots have the same label. */
    internal val sessionKey: Any
        get() = generation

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
                cancelledWhileOpen = state.value.cancelledWhileOpen,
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

    private fun report(category: PactErrorCategory, wasOpen: Boolean = false) {
        state.value =
            state.value.copy(
                error = category,
                cancelledWhileOpen = wasOpen && category == PactErrorCategory.CANCELLED,
                needsReconciliation =
                    state.value.needsReconciliation ||
                        category == PactErrorCategory.OUTCOME_UNKNOWN,
            )
    }

    internal fun checkEntry() {
        val current = state.value
        if (current.checking || current.busy || current.status != null) return
        launchOperation(VaultOperation.CHECK) { handle ->
            val entry = handle.entry()
            if (state.value.needsReconciliation && entry != VaultEntry.UNLOCK) {
                throw PactCoreException(PactErrorCategory.OUTCOME_UNKNOWN)
            }
            state.value.copy(entry = entry, operation = null)
        }
    }

    internal fun create() {
        if (state.value.needsReconciliation) return
        val next =
            if (state.value.entry == VaultEntry.RESUME) VaultOperation.RESUME
            else VaultOperation.CREATE
        run(next) { createVault() }
    }

    internal fun unlock() = run(VaultOperation.UNLOCK) { unlockVault() }

    internal fun save(label: String) = run(VaultOperation.SAVE) { setVaultLabel(label) }

    internal fun rotate() = run(VaultOperation.ROTATE_DATA) { rotateDek() }

    internal fun rotateRecipient(reviewed: VaultStatus) {
        if (state.value.status === reviewed)
            run(VaultOperation.ROTATE_RECIPIENT) { rotateRecipientSeed() }
    }

    internal fun verifySeed() = run(VaultOperation.VERIFY) { verifyRecipientSeed() }

    private fun run(kind: VaultOperation, operation: suspend VaultSession.() -> VaultStatus) {
        // A delayed tap cannot repeat a write after the session closes or its outcome changes.
        val stateBefore = state.value
        if (stateBefore.needsReconciliation && kind != VaultOperation.UNLOCK) return
        if (stateBefore.status == null && kind !in accessOperations) return
        launchOperation(kind) { handle ->
            VaultUiState(
                reconciled = stateBefore.needsReconciliation,
                status = handle.operation(),
                completed = kind.takeIf { state.value.status != null },
            )
        }
    }

    private fun launchOperation(
        kind: VaultOperation,
        operation: suspend (VaultSession) -> VaultUiState,
    ) {
        val create = factory ?: return
        if (state.value.busy || state.value.checking) return
        val expected = generation
        val observed = lastVerified
        val wasOpen = state.value.status != null
        state.value =
            state.value.copy(
                operation = kind,
                entry = null,
                error = null,
                completed = null,
                cancelledWhileOpen = false,
                reconciled = false,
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
                    if (kind != VaultOperation.CHECK) lastVerified = Any()
                    state.value = updated
                    if (haptics.value && updated.completed != null)
                        feedback.tryEmit(VaultFeedback.CONFIRM)
                }
            } catch (failure: PactCoreException) {
                if (generation === expected) {
                    lock()
                    report(failure.category, wasOpen)
                    if (
                        haptics.value &&
                            kind != VaultOperation.CHECK &&
                            failure.category != PactErrorCategory.CANCELLED
                    ) {
                        feedback.tryEmit(VaultFeedback.REJECT)
                    }
                } else if (
                    failure.category == PactErrorCategory.OUTCOME_UNKNOWN &&
                        lastVerified === observed
                ) {
                    state.value = state.value.copy(needsReconciliation = true)
                }
            }
        }
    }

    private companion object {
        val accessOperations =
            setOf(VaultOperation.CREATE, VaultOperation.RESUME, VaultOperation.UNLOCK)
    }

    override fun onCleared() {
        leaveForeground()
    }
}
