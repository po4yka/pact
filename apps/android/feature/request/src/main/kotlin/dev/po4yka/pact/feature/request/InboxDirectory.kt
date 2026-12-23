// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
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
    private val launchExclusive: (suspend () -> Unit) -> Unit,
) {
    var pendingBadge: ((Int, Boolean) -> Unit)? = null
        private set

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

    fun remove(device: SavedDevice) = withBook {
        it.remove(device)
        contents.reload(it)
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

    suspend fun previewRevocation(engine: PersistentRequests, bytes: ByteArray?) {
        contents.revocation.value = null
        val target =
            try {
                bytes?.let { engine.previewRevocation(it) }
            } catch (error: RequestException) {
                if (error.failure == RequestFailure.OutcomeUnknown) throw error
                null
            }
        currentCoroutineContext().ensureActive()
        if (target == null) {
            mutableState.update { it.copy(message = InboxMessage.RevocationFailed) }
        } else {
            contents.revocation.value = target
        }
    }

    fun withBook(block: suspend (PersistentRequests) -> Unit) {
        if (book.value != null) persistent?.let { launchExclusive { block(it) } }
    }
}
