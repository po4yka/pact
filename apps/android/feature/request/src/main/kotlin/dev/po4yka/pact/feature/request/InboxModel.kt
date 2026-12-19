// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel as cancelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The state and the actions of the inbox and the capsule send on the trial path (ADR-038).
 *
 * The model keeps the capsule bytes and the signed answer in memory only. [lock] ends the session
 * and clears everything. The model calls [session] from [scope], and it must run on the main
 * thread. The model decides by state: a pasted text is an answer when a request of this device
 * waits, else it is a request for review. It never tries one call and then the other, because an
 * error ends the operation. It takes no protocol decision: the Rust core checks each capsule.
 */
@Suppress("TooManyFunctions")
class InboxModel(
    private val session: RequestSession,
    private val scope: CoroutineScope,
    private val carrier: CarrierExplanation = CarrierExplanation.process,
    private val authorizeDirectory: suspend () -> Boolean = { false },
) {
    private val mutableState = MutableStateFlow(InboxState())
    private val mutableRoute = MutableStateFlow<RequestRoute>(RequestRoute.Inbox)
    val hasDirectory: Boolean
        get() = persistent != null

    internal val persistent = session as? PersistentRequests
    private val mutableBook = MutableStateFlow<ContactBook?>(null)
    internal val book = mutableBook.asStateFlow()
    private var task: Job? = null
    private var busy = false
    private var outgoingCapsule: ByteArray? = null
    private var answerCapsule: ByteArray? = null
    private var incomingCapsule: ByteArray? = null
    private var incomingOpen = false
    private var reviewScope: CoroutineScope? = null
    private var pairingScope: CoroutineScope? = null
    private var pairing: PairingModel? = null

    /** The state of the inbox. */
    val state: StateFlow<InboxState> = mutableState.asStateFlow()

    /** The screen that the Requests destination shows. */
    val route: StateFlow<RequestRoute> = mutableRoute.asStateFlow()

    internal fun unlock() {
        val engine = persistent ?: return
        if (book.value == null)
            launchExclusive {
                if (authorizeDirectory()) reload(engine)
                else mutableState.update { it.copy(message = InboxMessage.Locked) }
            }
    }

    /** Retire an unfinished unlock on background entry. */
    fun cancelUnlock() {
        if (persistent != null && book.value == null && busy) lock()
    }

    /** A tab switch cannot unlock the directory or start a prompt. */
    fun refresh() {
        if (persistent != null && book.value == null) return
        launchExclusive {
            if (persistent == null) sync()
            else if (mutableRoute.value == RequestRoute.Inbox) reload(persistent)
        }
    }

    /**
     * Makes a contact check request and opens the send screen for it. The call does nothing without
     * a contact, while a request of this device waits, or while a request of the peer is open: the
     * Rust core allows one operation, and it ends the session when a second one starts.
     */
    fun sendContactCheck() = sendRequest(null)

    internal fun sendRequest(draft: PaymentInput?) {
        dismissMessage()
        val current = mutableState.value
        if (!current.hasContact || outgoingCapsule != null || current.incoming != null) return
        launchExclusive {
            try {
                val capsule =
                    if (draft == null) session.request()
                    else checkNotNull(persistent).requestPayment(draft)
                if (persistent != null) {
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
                mutableRoute.value = RequestRoute.Send(SendKind.Request)
            } catch (_: RequestException) {
                fail(InboxMessage.RequestFailed)
            }
        }
    }

    /**
     * Opens the text that the user pasted. [text] is null when the clipboard has no text. A request
     * of this device that waits makes the text an answer; else it is a request to review.
     */
    fun paste(text: String?) {
        if (persistent != null && !state.value.hasContact) return
        dismissMessage()
        val capsule = text?.let(CapsuleText::decode)
        if (capsule == null) {
            mutableState.update { it.copy(message = InboxMessage.NothingUsable) }
            return
        }
        launchExclusive {
            try {
                if (outgoingCapsule != null) {
                    val result = session.accept(capsule)
                    if (result.decision != null || persistent == null) dropOutgoing()
                    else reload(persistent)
                    mutableState.update { it.copy(hasContact = true, message = null) }
                    mutableRoute.value = RequestRoute.Result(result)
                } else {
                    startReview(session.review(capsule), capsule)
                }
            } catch (_: RequestException) {
                fail(InboxMessage.CouldNotOpen)
            }
        }
    }

    /**
     * Opens the request in the inbox. The request keeps its operation until a decision fails. After
     * a failure the model reads the contact again. When the session ended, the model drops the
     * request and the kept capsule, and the failure screen offers no "Review again". Else the model
     * prepares the kept capsule again.
     */
    fun openIncoming() {
        dismissMessage()
        val request = mutableState.value.incoming ?: return
        if (incomingOpen) openReview(request) else reviewAgain()
    }

    /** The "Review again" action of the host: prepares the kept capsule again, if there is one. */
    fun reviewAgain() {
        dismissMessage()
        if (persistent != null && incomingOpen) {
            mutableState.value.incoming?.let(::openReview)
            return
        }
        val capsule = incomingCapsule
        if (capsule == null) {
            mutableRoute.value = RequestRoute.Inbox
            return
        }
        launchExclusive {
            try {
                startReview(session.review(capsule), capsule)
            } catch (_: RequestException) {
                fail(InboxMessage.CouldNotOpen)
            }
        }
    }

    /**
     * Opens the pairing flow. The call does nothing while the session has a contact, or while
     * another screen is open: the pairing starts a new exchange of the Rust core.
     */
    fun startPairing() {
        if (mutableRoute.value != RequestRoute.Inbox || busy) return
        if (persistent == null) openPairing()
        else if (book.value != null)
            launchExclusive {
                persistent.beginPairing()
                clear()
                openPairing()
            }
    }

    private fun openPairing() {
        dismissMessage()
        if (mutableState.value.hasContact || mutableRoute.value != RequestRoute.Inbox) return
        val parent = scope.coroutineContext[Job]
        val flowScope = CoroutineScope(scope.coroutineContext + SupervisorJob(parent))
        val flow = PairingModel(session, flowScope, exit = ::finishPairing)
        pairingScope = flowScope
        pairing = flow
        mutableRoute.value = RequestRoute.Pairing(flow)
    }

    /** Opens the send screen for the capsule of [kind], if the model keeps one. */
    fun send(kind: SendKind) {
        dismissMessage()
        if (capsule(kind) != null) mutableRoute.value = RequestRoute.Send(kind)
    }

    /** Recheck the deadline and the exact committed packet before the carrier receives it. */
    internal fun deliver(kind: SendKind, share: (String) -> Unit) {
        val screen = mutableRoute.value as? RequestRoute.Send ?: return
        val expected = capsule(kind)?.copyOf() ?: return
        launchExclusive {
            if (persistent != null) reload(persistent)
            if (mutableRoute.value !== screen) return@launchExclusive
            val current = capsule(kind)
            if (current == null || !current.contentEquals(expected)) {
                mutableRoute.value = RequestRoute.Inbox
                mutableState.update { it.copy(message = InboxMessage.NotSendable) }
            } else {
                share(CapsuleText.encode(current))
            }
        }
    }

    /** The text of the capsule of [kind] for the share sheet, or null when none is kept. */
    fun textToSend(kind: SendKind): String? = capsule(kind)?.let(CapsuleText::encode)

    /**
     * True until the first share of this app session. Then the send screen shows the full carrier
     * explanation. The flag is in [CarrierExplanation], in memory only: [lock] and a new model
     * after a rotation do not reset it, and nothing saves it.
     */
    val carrierExplanationPending: Boolean
        get() = carrier.pending

    /** Records that the user passed the full carrier explanation in this app session. */
    fun markCarrierExplained() {
        carrier.markExplained()
    }

    /** Removes the message of the inbox. */
    fun dismissMessage() {
        mutableState.update { it.copy(message = null) }
    }

    /**
     * Ends the current screen with the back gesture or the close action. The review of a decision
     * that runs system prompts does not end.
     */
    fun back() {
        when (val current = mutableRoute.value) {
            RequestRoute.Inbox -> Unit
            is RequestRoute.Review ->
                if (current.flow.state.value !is DecisionState.Authorizing) closeReview()
            is RequestRoute.Pairing -> current.model.back()
            RequestRoute.Payment,
            is RequestRoute.History,
            is RequestRoute.Export,
            is RequestRoute.Result,
            is RequestRoute.Send -> mutableRoute.value = RequestRoute.Inbox
        }
    }

    /**
     * Ends the session and clears all that the model keeps: the host calls it in the background.
     */
    fun lock() {
        task?.cancel()
        task = null
        busy = false
        mutableBook.value = null
        stopReview()
        stopPairing()
        session.lock()
        clear()
        mutableRoute.value = RequestRoute.Inbox
    }

    private fun capsule(kind: SendKind): ByteArray? =
        when (kind) {
            SendKind.Request -> outgoingCapsule
            SendKind.Answer -> answerCapsule
        }

    private suspend fun sync(leaveRoute: Boolean = true) {
        if (session.contact() == null) {
            clear()
            if (leaveRoute) mutableRoute.value = RequestRoute.Inbox
        } else {
            mutableState.update { it.copy(hasContact = true) }
        }
    }

    private suspend fun fail(message: InboxMessage) {
        stopReview()
        mutableRoute.value = RequestRoute.Inbox
        if (persistent == null) sync() else reload(persistent, book.value?.selected)
        mutableState.update { it.copy(message = message) }
    }

    private fun startReview(request: PreparedRequest, capsule: ByteArray) {
        incomingCapsule?.fill(0)
        incomingCapsule = capsule
        answerCapsule?.fill(0)
        answerCapsule = null
        incomingOpen = true
        mutableState.update {
            it.copy(hasContact = true, incoming = request, answer = false, message = null)
        }
        openReview(request)
    }

    private fun openReview(request: PreparedRequest) {
        stopReview()
        val parent = scope.coroutineContext[Job]
        val flowScope = CoroutineScope(scope.coroutineContext + SupervisorJob(parent))
        val flow = DecisionFlow(request, session, flowScope)
        reviewScope = flowScope
        flowScope.launch { flow.state.collect(::onDecision) }
        mutableRoute.value = RequestRoute.Review(request, flow)
    }

    private fun onDecision(state: DecisionState) {
        when (state) {
            is DecisionState.Signed -> {
                answerCapsule?.fill(0)
                answerCapsule = state.answer.bytes
                incomingCapsule?.fill(0)
                incomingCapsule = null
                incomingOpen = false
                mutableState.update { it.copy(incoming = null, answer = true) }
            }
            is DecisionState.Failed -> {
                incomingOpen = false
                if (persistent == null) scope.launch { sync(leaveRoute = false) }
                else launchExclusive { reload(persistent, book.value?.selected) }
            }
            else -> Unit
        }
    }

    private fun closeReview() {
        stopReview()
        mutableRoute.value = RequestRoute.Inbox
    }

    private fun finishPairing() {
        stopPairing()
        mutableRoute.value = RequestRoute.Inbox
        refresh()
    }

    private fun stopPairing() {
        pairing?.close()
        pairing = null
        pairingScope?.cancelScope()
        pairingScope = null
    }

    private fun stopReview() {
        reviewScope?.cancelScope()
        reviewScope = null
    }

    private fun dropOutgoing() {
        outgoingCapsule?.fill(0)
        outgoingCapsule = null
        mutableState.update { it.copy(outgoing = false) }
    }

    private fun clear() {
        outgoingCapsule?.fill(0)
        answerCapsule?.fill(0)
        incomingCapsule?.fill(0)
        outgoingCapsule = null
        answerCapsule = null
        incomingCapsule = null
        incomingOpen = false
        mutableState.value = InboxState()
    }

    internal fun select(contact: SavedContact) = withBook { reload(it, contact) }

    internal fun revoke(contact: SavedContact) = withBook {
        it.revoke(contact)
        reload(it)
        mutableState.update { state -> state.copy(message = InboxMessage.Revoked) }
    }

    internal fun cancel() = withBook {
        it.cancelPending()
        reload(it)
        mutableState.update { state -> state.copy(message = InboxMessage.Cancelled) }
    }

    internal fun journal() = withBook { mutableRoute.value = RequestRoute.History(it.history()) }

    internal fun clearHistory() = withBook {
        it.clearHistory()
        mutableRoute.value = RequestRoute.Inbox
        mutableState.update { state -> state.copy(message = InboxMessage.HistoryCleared) }
    }

    internal fun payment() {
        if (!busy && mutableState.value.hasContact) mutableRoute.value = RequestRoute.Payment
    }

    internal fun exportRevocation() = withBook {
        mutableRoute.value = RequestRoute.Export(RevocationText.encode(it.selfRevocation()))
    }

    internal fun applyRevocation(text: String?) = withBook {
        val bytes = RevocationText.decode(text)
        if (bytes == null) {
            mutableState.update { state -> state.copy(message = InboxMessage.RevocationFailed) }
        } else {
            val message =
                try {
                    it.applyRevocation(bytes)
                    InboxMessage.Revoked
                } catch (_: RequestException) {
                    InboxMessage.RevocationFailed
                }
            reload(it)
            mutableState.update { state -> state.copy(message = message) }
        }
    }

    private fun withBook(block: suspend (PersistentRequests) -> Unit) {
        if (book.value != null) persistent?.let { launchExclusive { block(it) } }
    }

    private suspend fun reload(engine: PersistentRequests, requested: SavedContact? = null) {
        val devices = engine.contacts()
        val current = if (requested == null) engine.contact() else null
        val selected = requested ?: devices.singleOrNull { it.deviceId == current }
        val active = selected?.let { engine.select(it) }
        clear()
        mutableBook.value = ContactBook(devices, active?.contact)
        if (active != null) resume(active)
    }

    private fun resume(active: ResumedContact) {
        outgoingCapsule = active.outgoing
        answerCapsule = active.reply
        incomingOpen = active.review != null
        mutableState.value =
            InboxState(
                hasContact = true,
                incoming = active.review,
                outgoing = active.outgoing != null,
                answer = active.reply != null,
            )
    }

    private fun launchExclusive(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        task = scope.launch {
            try {
                block()
            } catch (_: RequestException) {
                session.lock()
                clear()
                mutableBook.value = null
                mutableRoute.value = RequestRoute.Inbox
                mutableState.update { it.copy(message = InboxMessage.StorageFailed) }
            } finally {
                if (coroutineContext[Job]?.isActive == true) busy = false
            }
        }
    }
}
