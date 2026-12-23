// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Kept by the activity's model, without retaining a screen, a session or vault data. */
internal class DiscEntrance {
    var presented: Boolean = false
}

internal enum class VaultOperation {
    CHECK,
    CREATE,
    RESUME,
    UNLOCK,
    SAVE,
    ROTATE_DATA,
    VERIFY,
    ROTATE_RECIPIENT,
    PREPARE_JOURNAL,
    CLEAN_JOURNAL,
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
    val offersHelp: Boolean
        get() = entry == VaultEntry.CREATE || entry == VaultEntry.RESUME || error != null

    val checking: Boolean
        get() = operation == VaultOperation.CHECK

    val busy: Boolean
        get() = operation != null && !checking
}

internal class WelcomeGuide {
    private val lesson = MutableStateFlow<WelcomeLesson?>(WelcomeLesson(WelcomeStep.Meet))
    internal val current = lesson.asStateFlow()

    /** True after a check opened the vault screen. A later check then keeps that screen. */
    internal var checked by mutableStateOf(false)

    internal fun openHelp() {
        lesson.value = WelcomeLesson(WelcomeStep.Ready, fromHelp = true)
    }

    internal fun select(next: WelcomeStep?) {
        lesson.value = next?.let { lesson.value?.move(it) }
    }
}

/** The activity calls the lifecycle methods synchronously on its main thread. */
@HiltViewModel
class VaultViewModel @Inject constructor(@FfiDispatcher dispatcher: CoroutineDispatcher) :
    ViewModel() {
    internal val discEntrance = DiscEntrance()
    internal val welcome = WelcomeGuide()

    private val operations = VaultOperations(viewModelScope, dispatcher)
    internal val uiState = operations.uiState
    val hapticsEnabled = operations.haptics.asStateFlow()
    internal val feedbackEvents = operations.feedbackEvents

    init {
        addCloseable(AutoCloseable { leaveForeground() })
    }

    /** Scope drafts to an open session, even if two snapshots have the same label. */
    internal val sessionKey: Any
        get() = operations.generation

    fun setHapticsEnabled(enabled: Boolean) {
        operations.haptics.value = enabled
    }

    fun enterForeground(createSession: () -> VaultSession) =
        operations.enterForeground(createSession)

    fun leaveForeground() = operations.leaveForeground()

    fun lock() = operations.lock()

    internal fun checkEntry() = operations.checkEntry()

    internal fun create() {
        if (uiState.value.needsReconciliation) return
        val next =
            if (uiState.value.entry == VaultEntry.RESUME) VaultOperation.RESUME
            else VaultOperation.CREATE
        operations.run(next) { createVault() }
    }

    internal fun unlock() = operations.run(VaultOperation.UNLOCK) { unlockVault() }

    internal fun save(label: String) = operations.run(VaultOperation.SAVE) { setVaultLabel(label) }

    internal fun rotate() = operations.run(VaultOperation.ROTATE_DATA) { rotateDek() }

    internal fun actionsFor(reviewed: VaultStatus): VaultActions =
        VaultActions(
            save = ::save,
            rotate = ::rotate,
            verify = ::verifySeed,
            rotateRecipient = {
                if (uiState.value.status === reviewed)
                    operations.run(VaultOperation.ROTATE_RECIPIENT) { rotateRecipientSeed() }
            },
            prepare = {
                if (uiState.value.status === reviewed && reviewed.journal == null)
                    operations.run(VaultOperation.PREPARE_JOURNAL) { prepareJournal() }
            },
            clean = {
                if (
                    uiState.value.status === reviewed &&
                        (reviewed.journalCapacity?.removableBytes ?: 0u) > 0u
                )
                    operations.run(VaultOperation.CLEAN_JOURNAL) { cleanJournal() }
            },
        )

    internal fun verifySeed() = operations.run(VaultOperation.VERIFY) { verifyRecipientSeed() }
}

private class VaultOperations(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
) {
    private var factory: (() -> VaultSession)? = null
    private var session: VaultSession? = null
    var generation = Any()
        private set

    /** Only a successful read of the current snapshot settles an earlier commit. */
    private var lastVerified = Any()
    private val state = MutableStateFlow(VaultUiState())
    val uiState = state.asStateFlow()
    val haptics = MutableStateFlow(true)
    private val feedback = MutableSharedFlow<VaultFeedback>(extraBufferCapacity = 1)
    val feedbackEvents = feedback.asSharedFlow()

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

    fun checkEntry() {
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

    fun run(kind: VaultOperation, operation: suspend VaultSession.() -> VaultStatus) {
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
        val pending = PendingOperation(kind, generation, lastVerified, state.value.status != null)
        state.value =
            state.value.copy(
                operation = kind,
                entry = null,
                error = null,
                completed = null,
                cancelledWhileOpen = false,
                reconciled = false,
            )
        scope.launch {
            try {
                val current = acquireSession(pending, create) ?: return@launch
                val updated = operation(current)
                if (generation === pending.generation) complete(kind, updated)
            } catch (failure: PactCoreException) {
                fail(pending, failure.category)
            }
        }
    }

    private class PendingOperation(
        val kind: VaultOperation,
        val generation: Any,
        val lastVerified: Any,
        val wasOpen: Boolean,
    )

    private suspend fun acquireSession(
        pending: PendingOperation,
        create: () -> VaultSession,
    ): VaultSession? {
        if (generation !== pending.generation) return null
        val current = session ?: withContext(dispatcher) { create() }
        return if (generation === pending.generation) {
            session = current
            current
        } else {
            current.lockVault()
            null
        }
    }

    private fun complete(kind: VaultOperation, updated: VaultUiState) {
        if (kind != VaultOperation.CHECK) lastVerified = Any()
        state.value = updated
        if (haptics.value && updated.completed != null) feedback.tryEmit(VaultFeedback.CONFIRM)
    }

    private fun fail(pending: PendingOperation, category: PactErrorCategory) {
        if (generation !== pending.generation) {
            if (
                category == PactErrorCategory.OUTCOME_UNKNOWN &&
                    lastVerified === pending.lastVerified
            ) {
                state.value = state.value.copy(needsReconciliation = true)
            }
            return
        }
        lock()
        report(category, pending.wasOpen)
        if (category == PactErrorCategory.CANCELLED && pending.kind == VaultOperation.UNLOCK) {
            state.value = state.value.copy(entry = VaultEntry.UNLOCK)
        }
        if (
            haptics.value &&
                pending.kind != VaultOperation.CHECK &&
                category != PactErrorCategory.CANCELLED
        ) {
            feedback.tryEmit(VaultFeedback.REJECT)
        }
    }

    private companion object {
        val accessOperations =
            setOf(VaultOperation.CREATE, VaultOperation.RESUME, VaultOperation.UNLOCK)
    }
}
