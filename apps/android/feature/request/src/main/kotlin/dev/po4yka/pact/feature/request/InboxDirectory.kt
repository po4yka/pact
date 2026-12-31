// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.BiometricUse
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SavedDevice
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Directory actions share the exclusive operation and lock state of the inbox. */
internal class InboxDirectory(
    private val persistent: PersistentRequests?,
    private val contents: InboxContents,
    private val mutableState: MutableStateFlow<InboxState>,
    private val mutableRoute: MutableStateFlow<RequestRoute>,
    private val book: StateFlow<ContactBook?>,
    private val launchExclusive: (suspend () -> Unit) -> Boolean,
) {
    var pendingBadge: ((Int, Boolean) -> Unit)? = null
        private set

    /** The capsule that waits for the user after its route selected a contact. */
    val arrival = MutableStateFlow<Arrival?>(null)

    /**
     * Selects the contact whose route [capsule] names (ADR-051). The route is only a hint: the user
     * starts the check, and the core verifies the sender. [taken] runs when the capsule is kept.
     * Returns false without a change while another operation runs or the directory is locked.
     */
    fun open(capsule: ByteArray, taken: () -> Unit): Boolean {
        val engine = persistent
        if (engine == null || book.value == null) return false
        return launchExclusive {
            mutableState.update { it.copy(message = null) }
            val sender = engine.sender(capsule)
            currentCoroutineContext().ensureActive()
            arrive(engine, capsule, sender)
            taken()
        }
    }

    /**
     * Opens the kept review with [open]. A review of a contact that stored the biometric key is
     * read again from the journal, because the reason of the key can change in Settings.
     */
    fun reopen(request: PreparedRequest, open: (PreparedRequest) -> Unit) {
        val engine = persistent
        if (engine == null || request.biometricKey == BiometricUse.NotUsed) {
            open(request)
            return
        }
        launchExclusive {
            contents.reload(engine, book.value?.selected)
            val fresh = mutableState.value.incoming
            if (fresh != null) {
                open(fresh)
                return@launchExclusive
            }
            mutableRoute.value = RequestRoute.Inbox
            if (book.value?.selected != null) {
                mutableState.update { it.copy(message = InboxMessage.Expired) }
            }
        }
    }

    /** True when [capsule] names another contact than the selected one. The user sees that one. */
    suspend fun redirect(engine: PersistentRequests, capsule: ByteArray): Boolean {
        val sender = engine.sender(capsule)
        currentCoroutineContext().ensureActive()
        if (sender == null || sender.deviceId == book.value?.selected?.deviceId) return false
        arrive(engine, capsule, sender)
        return true
    }

    private suspend fun arrive(
        engine: PersistentRequests,
        capsule: ByteArray,
        sender: SavedContact?,
    ) {
        if (sender?.access == ContactAccess.Paused) {
            mutableState.update { it.copy(message = InboxMessage.ContactPaused) }
            return
        }
        if (sender != null && sender.deviceId != book.value?.selected?.deviceId) {
            contents.reload(engine, sender)
            currentCoroutineContext().ensureActive()
        }
        if (sender == null || sender.deviceId == book.value?.selected?.deviceId) {
            arrival.value = Arrival(capsule.copyOf(), sender)
        } else {
            mutableState.update { it.copy(message = InboxMessage.RotationPending) }
        }
    }

    /** Returns the capsule only for a check of the contact that the dialog showed. */
    fun close(shown: Arrival, check: Boolean): ByteArray? {
        val sender = shown.contact?.deviceId
        val current = arrival.compareAndSet(shown, null) && sender != null
        return shown.capsule.takeIf {
            check && current && sender == book.value?.selected?.deviceId
        }
    }

    fun badgeForSession(post: ((Int, Boolean) -> Unit)?) {
        if (post == null) pendingBadge?.invoke(0, false)
        pendingBadge = post
    }

    suspend fun refreshHistory(onNewRequest: (() -> Unit)? = null) {
        val engine = persistent ?: return
        if (book.value == null) return
        val post = pendingBadge
        if (post == null) onNewRequest?.invoke()
        val history = engine.history()
        currentCoroutineContext().ensureActive()
        mutableState.update { it.copy(historyCount = history.size) }
        if (post != null && post === pendingBadge) {
            val pending = history.count { it.incoming && it.status == RecordStatus.Reviewing }
            post(pending, onNewRequest != null)
        }
    }

    fun unlock(
        authorizeDirectory: suspend () -> Boolean,
        afterUnlock: (suspend (PersistentRequests) -> Unit)? = null,
    ) {
        val engine = persistent ?: return
        if (book.value == null)
            launchExclusive {
                val pending = mutableState.value
                if (!authorizeDirectory()) {
                    mutableState.update { it.copy(message = InboxMessage.Locked) }
                    return@launchExclusive
                }
                currentCoroutineContext().ensureActive()
                contents.reload(engine)
                currentCoroutineContext().ensureActive()
                if (pending.checkHistoryAfterUnlock) openHistory(engine, null, pending = pending)
                else afterUnlock?.invoke(engine)
            }
    }

    fun select(contact: SavedContact, opened: (() -> Unit)? = null) = withBook {
        contents.reload(it, contact)
        currentCoroutineContext().ensureActive()
        val selected = book.value?.selected
        if (
            selected?.deviceId == contact.deviceId &&
                selected.effectiveAccess != ContactAccess.Paused
        ) {
            opened?.invoke()
        }
    }

    /** A cancelled signature can leave the old route suspended in the journal. */
    suspend fun resumeDirectory(selected: SavedContact?) {
        val engine = checkNotNull(persistent)
        if (selected == null) engine.hasIdentity()
        else if (engine.select(selected) == null) {
            contents.reload(engine)
            mutableState.update { it.copy(message = InboxMessage.RotationPending) }
        }
    }

    fun revoke(contact: SavedContact) = withBook {
        it.revoke(contact)
        contents.reload(it)
        mutableState.update { state -> state.copy(message = InboxMessage.Revoked) }
    }

    fun openBlocked() = withBook {
        mutableState.update { state -> state.copy(message = null) }
        mutableRoute.value = RequestRoute.Blocked
    }

    fun openCheck() = withBook {
        mutableState.update { state -> state.copy(message = null) }
        mutableRoute.value = RequestRoute.Check
    }

    fun openManage() = withBook { mutableRoute.value = RequestRoute.Manage }

    /** The screen of the blocked devices stays open while it has a device to show. */
    fun remove(device: SavedDevice) = withBook {
        it.remove(device)
        contents.reload(it)
        val left = book.value?.saved.orEmpty().any(SavedDevice::blocked)
        if (mutableRoute.value == RequestRoute.Blocked && !left) {
            mutableRoute.value = RequestRoute.Inbox
        }
        refreshHistory()
        mutableState.update { state -> state.copy(message = InboxMessage.Removed) }
    }

    /**
     * A request that expires before the cancel is stale. This is not a storage failure. The error
     * closes the exchange, so the contact must be selected again.
     */
    fun cancel() = withBook {
        var closed: SavedContact? = null
        val message =
            try {
                it.cancelPending()
                InboxMessage.Cancelled
            } catch (error: RequestException) {
                if (error.failure != RequestFailure.Stale) throw error
                closed = book.value?.selected
                InboxMessage.NotSendable
            }
        contents.reload(it, closed)
        mutableState.update { state -> state.copy(message = message) }
    }

    fun journal(contact: SavedContact?) {
        val displayed = book.value ?: return
        if (contact != null && contact !in displayed.devices) return
        withBook { openHistory(it, contact, displayed) }
    }

    private suspend fun openHistory(
        engine: PersistentRequests,
        contact: SavedContact?,
        displayed: ContactBook? = book.value,
        pending: InboxState? = null,
    ) {
        if (displayed == null) return
        val records = engine.history()
        currentCoroutineContext().ensureActive()
        if (mutableRoute.value == RequestRoute.Inbox && book.value === displayed) {
            mutableState.update { it.copy(historyCount = records.size) }
            val match = pending?.historyRef?.match(records)
            mutableRoute.value =
                RequestRoute.History(
                    match?.let { kotlinx.collections.immutable.persistentListOf(it) } ?: records,
                    contact,
                    pending?.let { match != null },
                )
        }
    }

    fun clearHistory() = withBook {
        it.clearHistory()
        mutableRoute.value = RequestRoute.Inbox
        mutableState.update { state -> state.copy(message = InboxMessage.HistoryCleared) }
    }

    /** A result that comes after the user left the screen does not show on a different one. */
    fun previewRevocation(event: ByteArray?) = withBook { engine ->
        mutableState.update { it.copy(message = null, action = it.action + 1) }
        contents.revocation.value = null
        val screen = mutableRoute.value
        val target =
            try {
                event?.let { engine.previewRevocation(it) }
            } catch (error: RequestException) {
                if (error.failure == RequestFailure.OutcomeUnknown) throw error
                null
            }
        currentCoroutineContext().ensureActive()
        if (mutableRoute.value != screen) return@withBook
        if (target == null) {
            val message =
                if (event == null) InboxMessage.NotRevocation else InboxMessage.RevocationUnverified
            mutableState.update { it.copy(message = message) }
        } else {
            contents.revocation.value = target
        }
    }

    fun applyRevocation(preview: RevocationPreview) = withBook {
        contents.applyRevocation(it, preview)
        val blocked = mutableState.value.message == InboxMessage.Revoked
        if (mutableRoute.value == RequestRoute.Check && blocked) {
            mutableState.update { state -> state.copy(message = null) }
            mutableRoute.value = RequestRoute.Revoked(preview)
            refreshHistory()
        }
    }

    /** The list does not show an unconfirmed preview or an error that asks for the code. */
    fun closeCheck() {
        contents.revocation.value = null
        mutableState.update { state ->
            state.copy(message = state.message?.takeUnless { it.asksForCode })
        }
        mutableRoute.value = RequestRoute.Inbox
    }

    fun withBook(block: suspend (PersistentRequests) -> Unit) {
        if (book.value != null) persistent?.let { launchExclusive { block(it) } }
    }
}
