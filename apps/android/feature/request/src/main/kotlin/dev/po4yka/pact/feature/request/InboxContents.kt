// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Keeps the visible inbox in step with the packets of the selected contact. */
internal class InboxContents(
    private val mutableState: MutableStateFlow<InboxState>,
    private val mutableBook: MutableStateFlow<ContactBook?>,
) {
    private var outgoingCapsule: ByteArray? = null
    private var answerCapsule: ByteArray? = null
    var incomingCapsule: ByteArray? = null
        private set

    var incomingOpen = false

    var pendingBadge: ((Int, Boolean) -> Unit)? = null
        private set

    fun badgeForSession(post: ((Int, Boolean) -> Unit)?) {
        if (post == null) pendingBadge?.invoke(0, false)
        pendingBadge = post
    }

    suspend fun refreshHistory(engine: PersistentRequests?, onNewRequest: (() -> Unit)? = null) {
        if (engine == null || mutableBook.value == null) return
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

    fun capsule(kind: SendKind): ByteArray? =
        when (kind) {
            SendKind.Request -> outgoingCapsule
            SendKind.Answer -> answerCapsule
        }

    val canSend: Boolean
        get() = mutableState.value.run { hasContact && !outgoing && incoming == null }

    fun request(session: RequestSession, capsule: ByteArray) {
        if (session is PersistentRequests) {
            answerCapsule?.fill(0)
            answerCapsule = null
        }
        outgoingCapsule = capsule
        mutableState.update {
            it.copy(
                hasContact = true,
                outgoing = true,
                answer = answerCapsule != null,
                message = null,
            )
        }
    }

    fun reviewing(request: PreparedRequest, capsule: ByteArray) {
        incomingCapsule?.fill(0)
        incomingCapsule = capsule
        answerCapsule?.fill(0)
        answerCapsule = null
        incomingOpen = true
        mutableState.update {
            it.copy(hasContact = true, incoming = request, answer = false, message = null)
        }
    }

    fun signed(answer: ByteArray) {
        answerCapsule?.fill(0)
        answerCapsule = answer
        incomingCapsule?.fill(0)
        incomingCapsule = null
        incomingOpen = false
        mutableState.update { it.copy(incoming = null, answer = true) }
    }

    suspend fun accept(session: RequestSession, capsule: ByteArray): ResponseResult {
        val result = session.accept(capsule)
        if (result.decision != null || session !is PersistentRequests) {
            outgoingCapsule?.fill(0)
            outgoingCapsule = null
            mutableState.update { it.copy(outgoing = false, receiveOnly = false, message = null) }
        } else reload(session)
        return result
    }

    /** Recheck the expiry, recipient and committed bytes before the handoff. */
    suspend fun delivery(engine: PersistentRequests?, screen: RequestRoute.Send): ByteArray? {
        val device = screen.contact?.deviceId
        val expected = capsule(screen.kind)?.copyOf() ?: return null
        return try {
            if (engine != null) reload(engine)
            capsule(screen.kind)
                ?.takeIf {
                    device == mutableBook.value?.selected?.deviceId && it.contentEquals(expected)
                }
                ?.copyOf()
        } finally {
            expected.fill(0)
        }
    }

    fun clear(historyCount: Int? = null) {
        revocation.value = null
        outgoingCapsule?.fill(0)
        answerCapsule?.fill(0)
        incomingCapsule?.fill(0)
        outgoingCapsule = null
        answerCapsule = null
        incomingCapsule = null
        incomingOpen = false
        mutableState.value = InboxState(historyCount = historyCount)
    }

    val revocation = MutableStateFlow<RevocationPreview?>(null)

    suspend fun previewRevocation(engine: PersistentRequests, bytes: ByteArray?) {
        revocation.value = null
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
            revocation.value = target
        }
    }

    suspend fun applyRevocation(engine: PersistentRequests, preview: RevocationPreview) {
        if (!revocation.compareAndSet(preview, null)) return
        val message =
            try {
                engine.applyRevocation(preview)
                InboxMessage.Revoked
            } catch (error: RequestException) {
                if (error.failure == RequestFailure.OutcomeUnknown) throw error
                InboxMessage.RevocationFailed
            }
        reload(engine)
        mutableState.update { it.copy(message = message) }
    }

    /** A cancelled signature can leave the old route suspended in the journal. */
    suspend fun resumeDirectory(engine: PersistentRequests, selected: SavedContact?) {
        if (selected == null) engine.hasIdentity()
        else if (engine.select(selected) == null) {
            reload(engine)
            mutableState.update { it.copy(message = InboxMessage.RotationPending) }
        }
    }

    suspend fun revoke(engine: PersistentRequests, contact: SavedContact) {
        engine.revoke(contact)
        reload(engine)
        mutableState.update { state -> state.copy(message = InboxMessage.Revoked) }
    }

    suspend fun cancel(engine: PersistentRequests) {
        engine.cancelPending()
        reload(engine)
        mutableState.update { state -> state.copy(message = InboxMessage.Cancelled) }
    }

    suspend fun reload(engine: PersistentRequests, requested: SavedContact? = null) {
        val devices = engine.contacts()
        val hasIdentity = devices.isNotEmpty() || engine.hasIdentity()
        val current = if (requested == null) engine.contact() else null
        val selected = devices.singleOrNull {
            it.deviceId == (requested?.deviceId ?: current) && it.access != ContactAccess.Paused
        }
        val active = selected?.let { engine.select(it) }
        // A delivery rechecks the selected device without adding a journal entry.
        clear(mutableState.value.historyCount)
        mutableBook.value = ContactBook(devices, active?.contact, hasIdentity)
        if (active != null) resume(active)
        else if (selected != null)
            mutableState.update { it.copy(message = InboxMessage.RotationPending) }
    }

    private fun resume(active: ResumedContact) {
        outgoingCapsule = active.outgoing
        answerCapsule = active.reply
        incomingOpen = active.review != null
        mutableState.value =
            mutableState.value.copy(
                hasContact = true,
                incoming = active.review,
                outgoing = active.pending,
                receiveOnly = active.pending && active.outgoing == null,
                answer = active.reply != null,
            )
    }
}
