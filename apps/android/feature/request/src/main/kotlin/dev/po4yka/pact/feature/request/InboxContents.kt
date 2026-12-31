// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RecordStatus
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestRecord
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Keeps the visible inbox in step with the packets of the selected contact. */
internal class InboxContents(
    private val mutableState: MutableStateFlow<InboxState>,
    private val mutableBook: MutableStateFlow<ContactBook?>,
) {
    private var outgoingCapsule: ByteArray? = null
    private val deadlines = mutableMapOf<String, SentDeadline>()
    private var answerCapsule: ByteArray? = null
    var incomingCapsule: ByteArray? = null
        private set

    var incomingOpen = false

    fun capsule(kind: SendKind): ByteArray? =
        when (kind) {
            SendKind.Request -> outgoingCapsule
            SendKind.Answer -> answerCapsule
        }

    val canSend: Boolean
        get() = mutableState.value.run { hasContact && !outgoing && incoming == null }

    fun request(
        session: RequestSession,
        capsule: ByteArray,
        kind: RequestKind,
        deadline: SentDeadline,
    ) {
        if (session is PersistentRequests) {
            answerCapsule?.fill(0)
            answerCapsule = null
        }
        outgoingCapsule = capsule
        mutableBook.value?.selected?.let { deadlines[it.deviceId] = deadline }
        mutableState.update {
            it.copy(
                hasContact = true,
                outgoing = true,
                outgoingKind = kind,
                outgoingDeadline = deadline,
                answer = answerCapsule != null,
                message = null,
            )
        }
    }

    /** A failed send can leave a new request. The deadline of the last one is not its deadline. */
    fun forgetDeadline() {
        mutableBook.value?.selected?.let { deadlines -= it.deviceId }
    }

    fun forgetDeadlines() = deadlines.clear()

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
        val deadline = mutableState.value.incoming?.let { SentDeadline(it.freshness, it.expiresAt) }
        mutableBook.value?.selected?.let {
            if (deadline == null) deadlines -= it.deviceId else deadlines[it.deviceId] = deadline
        }
        mutableState.update { it.copy(incoming = null, answer = true, answerDeadline = deadline) }
    }

    /** The journal keeps the terms of the waiting request, also after a restart. */
    suspend fun waitingRequest(
        engine: PersistentRequests?,
        contact: SavedContact?,
    ): RequestRecord? {
        val device = contact?.deviceId ?: return null
        return engine?.history()?.firstOrNull {
            !it.incoming && it.status == RecordStatus.Pending && it.deviceId == device
        }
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
    suspend fun deliver(
        engine: PersistentRequests?,
        route: MutableStateFlow<RequestRoute>,
        screen: RequestRoute.Send,
        share: (ByteArray) -> Unit,
    ) {
        val packet = delivery(engine, screen)
        if (route.value !== screen) return
        if (packet == null) {
            route.value = RequestRoute.Inbox
            mutableState.update { it.copy(message = InboxMessage.NotSendable) }
        } else share(packet)
    }

    private suspend fun delivery(
        engine: PersistentRequests?,
        screen: RequestRoute.Send,
    ): ByteArray? {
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

    /**
     * [added] is the device ID of a contact that a pairing added. [kept] is the mark that a reload
     * without an operation keeps, for example after a tab switch. All other reloads end the mark.
     */
    suspend fun reload(
        engine: PersistentRequests,
        requested: SavedContact? = null,
        added: String? = null,
        kept: NewContact? = null,
    ) {
        val devices = engine.contacts()
        val hasIdentity = devices.isNotEmpty() || engine.hasIdentity()
        val current = if (requested == null) engine.contact() else null
        val selected = devices.singleOrNull {
            it.deviceId == (requested?.deviceId ?: current) && it.access != ContactAccess.Paused
        }
        val active = selected?.let { engine.select(it) }
        val sent = active?.takeIf { it.pending }?.let { waitingRequest(engine, it.contact) }
        clear(mutableState.value.historyCount)
        mutableBook.value =
            ContactBook(
                devices,
                active?.contact,
                hasIdentity,
                engine.remoteStage(),
                NewContact.of(devices, added) ?: kept?.takeIf { it.isIn(devices) },
                engine.savedDevices(),
            )
        if (active != null) resume(active, sent?.kind)
        else if (selected != null)
            mutableState.update { it.copy(message = InboxMessage.RotationPending) }
    }

    private fun resume(active: ResumedContact, sent: RequestKind?) {
        outgoingCapsule = active.outgoing
        answerCapsule = active.reply
        incomingOpen = active.review != null
        mutableState.value =
            mutableState.value.copy(
                hasContact = true,
                incoming = active.review,
                outgoing = active.pending,
                outgoingKind = sent,
                outgoingDeadline = deadlines[active.contact.deviceId]?.takeIf { active.pending },
                receiveOnly = active.pending && active.outgoing == null,
                answer = active.reply != null,
                answerDeadline =
                    deadlines[active.contact.deviceId]?.takeIf {
                        active.reply != null && !active.pending
                    },
            )
    }
}
