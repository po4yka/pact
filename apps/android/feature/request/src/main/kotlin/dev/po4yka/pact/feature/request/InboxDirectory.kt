// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.SavedContact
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

    suspend fun refreshBadge(onNewRequest: (() -> Unit)? = null) {
        val engine = persistent ?: return
        val post = pendingBadge
        if (post == null) {
            onNewRequest?.invoke()
        } else if (book.value != null) {
            val pending =
                engine.history().count { it.incoming && it.status == RecordStatus.Reviewing }
            if (post === pendingBadge) post(pending, onNewRequest != null)
        }
    }

    fun unlock(authorizeDirectory: suspend () -> Boolean) {
        val engine = persistent ?: return
        if (book.value == null)
            launchExclusive {
                if (authorizeDirectory()) contents.reload(engine)
                else mutableState.update { it.copy(message = InboxMessage.Locked) }
            }
    }

    fun select(contact: SavedContact) = withBook { contents.reload(it, contact) }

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

    fun cancel() = withBook {
        it.cancelPending()
        contents.reload(it)
        mutableState.update { state -> state.copy(message = InboxMessage.Cancelled) }
    }

    fun journal() = withBook { mutableRoute.value = RequestRoute.History(it.history()) }

    fun clearHistory() = withBook {
        it.clearHistory()
        mutableRoute.value = RequestRoute.Inbox
        mutableState.update { state -> state.copy(message = InboxMessage.HistoryCleared) }
    }

    fun applyRevocation(text: String?) = withBook {
        contents.applyRevocation(it, text)
    }

    fun withBook(block: suspend (PersistentRequests) -> Unit) {
        if (book.value != null) persistent?.let { launchExclusive { block(it) } }
    }
}
