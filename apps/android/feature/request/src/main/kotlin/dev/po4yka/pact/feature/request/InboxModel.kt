// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Immutable
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The kind of capsule that the send screen sends. */
enum class SendKind {
    /** A request that waits for an answer. */
    Request,

    /** The signed answer to a request. */
    Answer,
}

/** A short message of the inbox. The next action of the user removes it. */
enum class InboxMessage {
    /** The clipboard has no text of a Pact capsule. */
    NothingUsable,

    /** The Rust core did not open the text, and the session with the contact ended. */
    CouldNotOpen,

    /** The Rust core did not make the request, and the session with the contact ended. */
    RequestFailed,
}

/**
 * What the inbox shows (ADR-038): one paired device and one operation at a time. The state keeps no
 * capsule bytes: [InboxModel] keeps them in memory and gives the text of a capsule only to the send
 * screen.
 */
@Immutable
data class InboxState(
    /** True when the session has a paired contact. */
    val hasContact: Boolean = false,
    /** The request that waits for the decision of the user. */
    val incoming: PreparedRequest? = null,
    /** True when the request of this device waits for an answer. */
    val outgoing: Boolean = false,
    /** True when a signed answer waits for the send, until the next review. */
    val answer: Boolean = false,
    /** The message of the last action, or null. */
    val message: InboxMessage? = null,
)

/** The screen of the request flow that the Requests destination shows (local state only). */
sealed interface RequestRoute {
    /** The inbox. */
    data object Inbox : RequestRoute

    /** The review of [request] and its decision [flow]. */
    class Review(val request: PreparedRequest, val flow: DecisionFlow) : RequestRoute

    /** The result of an answer. */
    class Result(val result: ResponseResult) : RequestRoute

    /** The send screen of a capsule of [kind]. */
    data class Send(val kind: SendKind) : RequestRoute

    /** The pairing flow of [model]. */
    class Pairing(val model: PairingModel) : RequestRoute
}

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
) {
    private val mutableState = MutableStateFlow(InboxState())
    private val mutableRoute = MutableStateFlow<RequestRoute>(RequestRoute.Inbox)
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

    /** Reads the contact of the session again. Without a contact the model drops all it keeps. */
    fun refresh() {
        launchExclusive { sync() }
    }

    /**
     * Makes a contact check request and opens the send screen for it. The call does nothing without
     * a contact, while a request of this device waits, or while a request of the peer is open: the
     * Rust core allows one operation, and it ends the session when a second one starts.
     */
    fun sendContactCheck() {
        dismissMessage()
        val current = mutableState.value
        if (!current.hasContact || outgoingCapsule != null || current.incoming != null) return
        launchExclusive {
            try {
                val capsule = session.request()
                outgoingCapsule = capsule
                mutableState.update { it.copy(hasContact = true, outgoing = true, message = null) }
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
                    dropOutgoing()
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
            is RequestRoute.Result,
            is RequestRoute.Send -> mutableRoute.value = RequestRoute.Inbox
        }
    }

    /**
     * Ends the session and clears all that the model keeps: the host calls it in the background.
     */
    fun lock() {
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
        sync()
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
                scope.launch { sync(leaveRoute = false) }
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
        pairingScope?.cancel()
        pairingScope = null
    }

    private fun stopReview() {
        reviewScope?.cancel()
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

    private fun launchExclusive(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } finally {
                busy = false
            }
        }
    }
}

/**
 * The actions of the inbox. [paste] gets the text of the primary clip, or null. [endSession] ends
 * the trial session of the process. It is null in a build that has no such action (ADR-038). [pair]
 * opens the pairing flow. It is null in a build that has no QR scanner, and then the inbox without
 * a contact shows no pairing action.
 */
@Immutable
data class InboxActions(
    val openIncoming: () -> Unit,
    val sendRequestAgain: () -> Unit,
    val sendAnswerAgain: () -> Unit,
    val sendContactCheck: () -> Unit,
    val paste: (String?) -> Unit,
    val endSession: (() -> Unit)? = null,
    val pair: (() -> Unit)? = null,
)
