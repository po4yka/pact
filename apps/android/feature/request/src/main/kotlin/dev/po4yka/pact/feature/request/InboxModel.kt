// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel as cancelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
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
    private val onNewRequest: () -> Unit = {},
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
    private val contents = InboxContents(mutableState, mutableBook)
    private var reviewScope: CoroutineScope? = null
    private var pairingScope: CoroutineScope? = null
    private var pairing: PairingModel? = null

    internal val pendingBadge
        get() = contents.pendingBadge

    internal fun badgeForSession(post: ((Int, Boolean) -> Unit)?) = contents.badgeForSession(post)

    /** The state of the inbox. */
    val state: StateFlow<InboxState> = mutableState.asStateFlow()

    /** The screen that the Requests destination shows. */
    val route: StateFlow<RequestRoute> = mutableRoute.asStateFlow()

    internal fun unlock() {
        val engine = persistent ?: return
        if (book.value == null)
            launchExclusive {
                if (authorizeDirectory()) contents.reload(engine)
                else mutableState.update { it.copy(message = InboxMessage.Locked) }
            }
    }

    /** Retire an unfinished unlock on background entry. */
    fun cancelUnlock() {
        if (persistent != null && book.value == null && busy) lock()
    }

    /** A device task can close while its last journal write is still running. */
    internal fun refreshAfterTask(displayed: ContactBook) {
        scope.launch {
            task?.join()
            withSelection(displayed, ::refresh)
        }
    }

    /** A tab switch cannot unlock the directory or start a prompt. */
    fun refresh() {
        if (persistent != null && book.value == null) return
        launchExclusive {
            if (persistent == null) sync()
            else if (mutableRoute.value == RequestRoute.Inbox) contents.reload(persistent)
        }
    }

    /**
     * Makes a contact check request and opens the send screen for it. The call does nothing without
     * a contact, while a request of this device waits, or while a request of the peer is open: the
     * Rust core allows one operation, and it ends the session when a second one starts.
     */
    fun sendContactCheck() = sendRequest { session.request() }

    internal fun sendDeferredCheck(displayed: ContactBook) {
        withSelection(displayed) {
            if (displayed.selected != null)
                sendRequest { checkNotNull(persistent).requestDeferred(null) }
        }
    }

    internal fun sendPayment(
        screen: RequestRoute.Payment,
        draft: PaymentInput,
        deferred: Boolean = false,
    ) {
        if (screen === route.value && screen.contact === book.value?.selected)
            sendRequest {
                val api = checkNotNull(persistent)
                if (deferred) api.requestDeferred(draft) else api.requestPayment(draft)
            }
    }

    internal fun sendConsent(screen: RequestRoute.Proposal, terms: Consent) {
        if (screen === route.value && screen.contact === book.value?.selected)
            sendRequest { checkNotNull(persistent).requestConsent(terms) }
    }

    private fun sendRequest(sign: suspend () -> ByteArray) {
        dismissMessage()
        if (!contents.canSend) return
        launchExclusive {
            try {
                contents.request(session, sign())
                mutableRoute.value = RequestRoute.Send(SendKind.Request, book.value?.selected)
            } catch (error: RequestException) {
                fail(error, InboxMessage.RequestFailed)
                return@launchExclusive
            }
            contents.refreshHistory(persistent)
        }
    }

    /**
     * Opens the text that the user pasted. [text] is null when the clipboard has no text. A request
     * of this device that waits makes the text an answer; else it is a request to review.
     */
    fun paste(text: String?) {
        receivePacket(text?.let(CapsuleText::decode))
    }

    internal fun receivePacket(capsule: ByteArray?) {
        if (persistent != null && !state.value.hasContact) return
        dismissMessage()
        if (capsule == null) {
            mutableState.update { it.copy(message = InboxMessage.NothingUsable) }
            return
        }
        launchExclusive {
            try {
                if (state.value.outgoing) {
                    mutableRoute.value = RequestRoute.Result(contents.accept(session, capsule))
                } else {
                    startReview(session.review(capsule), capsule)
                    contents.refreshHistory(persistent, onNewRequest)
                }
            } catch (error: RequestException) {
                fail(error, InboxMessage.CouldNotOpen)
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
        if (busy) return
        dismissMessage()
        val request = mutableState.value.incoming ?: return
        if (contents.incomingOpen) openReview(request) else reviewAgain()
    }

    /** The "Review again" action of the host: prepares the kept capsule again, if there is one. */
    fun reviewAgain() {
        dismissMessage()
        if (persistent != null && contents.incomingOpen) {
            mutableState.value.incoming?.let(::openReview)
            return
        }
        val capsule = contents.incomingCapsule
        if (capsule == null) {
            mutableRoute.value = RequestRoute.Inbox
            return
        }
        launchExclusive {
            try {
                startReview(session.review(capsule), capsule)
            } catch (error: RequestException) {
                fail(error, InboxMessage.CouldNotOpen)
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
                mutableBook.value = null
                contents.clear()
                openPairing()
            }
    }

    private fun openPairing() {
        dismissMessage()
        if (mutableState.value.hasContact || mutableRoute.value != RequestRoute.Inbox) return
        val parent = scope.coroutineContext[Job]
        val flowScope = CoroutineScope(scope.coroutineContext + SupervisorJob(parent))
        val flow =
            PairingModel(
                session,
                flowScope,
                exit = ::finishPairing,
                uncertain = ::storageFailed,
                lockSession = ::lockSession,
            )
        pairingScope = flowScope
        pairing = flow
        mutableRoute.value = RequestRoute.Pairing(flow)
    }

    /** Opens the send screen for the capsule of [kind], if the model keeps one. */
    fun send(kind: SendKind) {
        dismissMessage()
        if (!busy && contents.capsule(kind) != null)
            mutableRoute.value = RequestRoute.Send(kind, book.value?.selected)
    }

    /** Recheck the deadline and the exact committed packet before the carrier receives it. */
    internal fun deliver(screen: RequestRoute.Send, share: (String) -> Unit) {
        deliverPacket(screen) { share(CapsuleText.encode(it)) }
    }

    internal suspend fun awaitPacket(screen: RequestRoute.Send): ByteArray? {
        var file: ByteArray? = null
        deliverPacket(screen) { file = it }?.join()
        return file?.takeIf { route.value === screen }
    }

    private fun deliverPacket(screen: RequestRoute.Send, share: (ByteArray) -> Unit): Job? {
        if (screen !== route.value || busy) return null
        launchExclusive {
            val packet = contents.delivery(persistent, screen)
            if (mutableRoute.value !== screen) return@launchExclusive
            if (packet == null) {
                mutableRoute.value = RequestRoute.Inbox
                mutableState.update { it.copy(message = InboxMessage.NotSendable) }
            } else share(packet)
        }
        return task
    }

    /** The text of the capsule of [kind] for the share sheet, or null when none is kept. */
    fun textToSend(kind: SendKind): String? = contents.capsule(kind)?.let(CapsuleText::encode)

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
            is RequestRoute.Review -> closeReview(current.flow.state.value)
            is RequestRoute.Pairing -> current.model.back()
            is RequestRoute.Proposal,
            is RequestRoute.Payment,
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
        lockSession()
        contents.clear()
        mutableRoute.value = RequestRoute.Inbox
    }

    private fun lockSession() {
        badgeForSession(null)
        session.lock()
    }

    private suspend fun sync(leaveRoute: Boolean = true) {
        if (session.contact() == null) {
            contents.clear()
            if (leaveRoute) mutableRoute.value = RequestRoute.Inbox
        } else {
            mutableState.update { it.copy(hasContact = true) }
        }
    }

    private suspend fun fail(error: RequestException, message: InboxMessage) {
        if (error.failure == RequestFailure.OutcomeUnknown) throw error
        if (persistent != null && book.value == null) return
        stopReview()
        mutableRoute.value = RequestRoute.Inbox
        if (persistent == null) sync() else contents.reload(persistent, book.value?.selected)
        val notice =
            if (error.failure == RequestFailure.Cancelled) InboxMessage.PromptCancelled else message
        mutableState.update { it.copy(message = notice) }
    }

    private fun startReview(request: PreparedRequest, capsule: ByteArray) {
        contents.reviewing(request, capsule)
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
                contents.signed(state.answer.bytes)
                if (persistent != null) launchExclusive { contents.refreshHistory(persistent) }
            }
            is DecisionState.Failed -> {
                contents.incomingOpen = false
                if (persistent == null) scope.launch { sync(leaveRoute = false) }
                else if (state.failure == DecisionFailure.OutcomeUnknown) {
                    lockSession()
                    contents.clear()
                    mutableBook.value = null
                } else launchExclusive { contents.reload(persistent, book.value?.selected) }
            }
            else -> Unit
        }
    }

    private fun closeReview(state: DecisionState) {
        if (state is DecisionState.Authorizing) return
        stopReview()
        mutableRoute.value = RequestRoute.Inbox
        if (state == DecisionState.Expired) clearExpiredRequest()
    }

    internal fun expireIncoming(request: PreparedRequest, now: Instant) {
        if (route.value != RequestRoute.Inbox || state.value.incoming !== request) return
        if (now >= request.expiresAt) clearExpiredRequest()
    }

    private fun clearExpiredRequest() {
        contents.clear(mutableState.value.historyCount)
        if (persistent == null) refresh() else book.value?.let(::refreshAfterTask)
    }

    private fun finishPairing() {
        val saved = pairing?.state?.value?.step == PairingStep.Waiting
        stopPairing()
        mutableRoute.value = RequestRoute.Inbox
        if (persistent == null) refresh()
        else if (saved) launchExclusive { contents.reload(persistent) }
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

    internal fun select(contact: SavedContact) = withBook { contents.reload(it, contact) }

    internal suspend fun resumeDirectory(selected: SavedContact?) =
        contents.resumeDirectory(checkNotNull(persistent), selected)

    internal fun revoke(contact: SavedContact) = withBook { contents.revoke(it, contact) }

    internal fun cancel() = withBook { contents.cancel(it) }

    internal fun journal(contact: SavedContact? = null) {
        val displayed = book.value ?: return
        if (contact != null && contact !in displayed.devices) return
        withBook {
            val records = it.history()
            withSelection(displayed) { mutableRoute.value = RequestRoute.History(records, contact) }
        }
    }

    internal fun clearHistory() = withBook {
        it.clearHistory()
        mutableRoute.value = RequestRoute.Inbox
        mutableState.update { state -> state.copy(message = InboxMessage.HistoryCleared) }
    }

    internal fun propose() {
        val current = book.value ?: return
        val selected = current.selected ?: return
        if (!busy && contents.canSend && route.value == RequestRoute.Inbox)
            mutableRoute.value = RequestRoute.Proposal(selected, current.devices)
    }

    internal fun payment() {
        val selected = book.value?.selected ?: return
        if (!busy && contents.canSend && route.value == RequestRoute.Inbox)
            mutableRoute.value = RequestRoute.Payment(selected)
    }

    internal fun exportRevocation() = withBook {
        try {
            mutableRoute.value = RequestRoute.Export(RevocationText.encode(it.selfRevocation()))
        } catch (error: RequestException) {
            if (error.failure != RequestFailure.Cancelled) throw error
            fail(error, InboxMessage.PromptCancelled)
        }
    }

    internal val revocation = contents.revocation.asStateFlow()

    internal fun previewRevocation(event: ByteArray?) = withBook {
        dismissMessage()
        contents.previewRevocation(it, event)
    }

    internal fun dismissRevocation(preview: RevocationPreview) {
        contents.revocation.compareAndSet(preview, null)
    }

    internal fun applyRevocation(preview: RevocationPreview) = withBook {
        contents.applyRevocation(it, preview)
    }

    private fun withBook(block: suspend (PersistentRequests) -> Unit) {
        if (book.value != null) persistent?.let { launchExclusive { block(it) } }
    }

    internal fun restored() {
        lock()
        mutableState.update { it.copy(message = InboxMessage.Restored) }
    }

    private fun storageFailed() {
        lock()
        mutableState.update { it.copy(message = InboxMessage.StorageFailed) }
    }

    internal fun launchExclusive(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        task = scope.launch {
            try {
                block()
                if (route.value == RequestRoute.Inbox) contents.refreshHistory(persistent)
            } catch (_: RequestException) {
                if (isActive) storageFailed()
            } finally {
                if (isActive) busy = false
            }
        }
    }
}
