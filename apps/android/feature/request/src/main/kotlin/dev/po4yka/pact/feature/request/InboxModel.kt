// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    internal var task: Job? = null
        private set

    private var busy = false
    private val mutableSending = MutableStateFlow(false)

    /** True while a new request waits for its system prompts and its journal write. */
    internal val sending = mutableSending.asStateFlow()
    private val contents = InboxContents(mutableState, mutableBook)
    private val flows = InboxFlows(session, scope)
    internal val directory =
        InboxDirectory(persistent, contents, mutableState, mutableRoute, book, ::launchExclusive)

    internal val drafts =
        InboxDrafts(book, mutableRoute, persistent, { !busy && contents.canSend }, ::sendRequest)

    internal val pendingBadge
        get() = directory.pendingBadge

    internal fun badgeForSession(post: ((Int, Boolean) -> Unit)?) = directory.badgeForSession(post)

    internal val deviceName = DeviceNameDraft(session)

    /** The key of a saved archive that the user did not confirm yet. */
    internal val recoveryKey = MutableStateFlow<String?>(null)

    /** Writes an archive also when its screen closes, then shows the key or reports its loss. */
    internal fun keepRecoveryKey(save: suspend () -> String?) {
        scope.launch {
            val key = save() ?: return@launch
            if (book.value != null) recoveryKey.value = key
            else mutableState.update { it.copy(message = InboxMessage.RecoveryKeyLost) }
        }
    }

    /** The state of the inbox. */
    val state: StateFlow<InboxState> = mutableState.asStateFlow()

    /** The screen that the Requests destination shows. */
    val route: StateFlow<RequestRoute> = mutableRoute.asStateFlow()

    internal fun unlock() = directory.unlock(authorizeDirectory)

    /** Retire an unfinished unlock on background entry. */
    fun cancelUnlock() {
        if (persistent != null && book.value == null && busy) lock()
    }

    /** A device task can close while its last journal write is still running. */
    internal fun refreshAfterTask(displayed: ContactBook, notice: InboxMessage? = null) {
        scope.launch {
            task?.join()
            if (route.value.hasTools && book.value === displayed) refresh(notice)
        }
    }

    /**
     * A tab switch cannot unlock the directory or start a prompt. A reload clears the message, so
     * [notice] comes after it.
     */
    fun refresh(notice: InboxMessage? = null) {
        if (persistent != null && book.value == null) return
        launchExclusive {
            if (persistent == null) sync()
            else if (mutableRoute.value.hasTools) {
                contents.reload(persistent, kept = book.value?.added)
            }
            if (notice != null) mutableState.update { it.copy(message = notice) }
        }
    }

    /**
     * Makes a contact check request and opens the send screen for it. The call does nothing without
     * a contact, while a request of this device waits, or while a request of the peer is open: the
     * Rust core allows one operation, and it ends the session when a second one starts.
     */
    fun sendContactCheck() =
        sendRequest(Freshness.Interactive, RequestKind.ContactCheck) { session.request() }

    private fun sendRequest(validity: Freshness, kind: RequestKind, sign: suspend () -> ByteArray) {
        dismissMessage()
        if (!contents.canSend) return
        launchExclusive {
            val start = Instant.now().truncatedTo(ChronoUnit.SECONDS)
            val deadline = SentDeadline(validity, start + validity.lifetime)
            contents.forgetDeadline()
            mutableSending.value = true
            try {
                contents.request(session, sign(), kind, deadline)
                mutableRoute.value = RequestRoute.Send(SendKind.Request, book.value?.selected)
            } catch (error: RequestException) {
                fail(error, InboxMessage.RequestFailed)
                return@launchExclusive
            } finally {
                if (currentCoroutineContext().isActive) mutableSending.value = false
            }
            directory.refreshHistory()
        }
    }

    /**
     * Opens the text that the user pasted. [text] is null when the clipboard has no text. A request
     * of this device that waits makes the text an answer; else it is a request to review.
     */
    fun paste(text: String?) {
        val capsule = text?.let(CapsuleText::decode)
        if (capsule == null || persistent == null || state.value.hasContact) receivePacket(capsule)
        else openArrival(capsule)
    }

    internal val arrival = directory.arrival.asStateFlow()

    internal fun closeArrival(shown: Arrival, check: Boolean) {
        if (!busy) directory.close(shown, check)?.let(::receivePacket)
    }

    internal fun receivePacket(capsule: ByteArray?) {
        if (persistent != null && book.value == null) return
        dismissMessage()
        if (capsule == null) mutableState.update { it.copy(message = InboxMessage.NothingUsable) }
        if (capsule == null || (persistent != null && !state.value.hasContact)) return
        launchExclusive {
            if (persistent != null && directory.redirect(persistent, capsule))
                return@launchExclusive
            try {
                if (state.value.outgoing) {
                    val contact = book.value?.selected
                    val request = contents.waitingRequest(persistent, contact)
                    mutableRoute.value =
                        RequestRoute.Result(contents.accept(session, capsule), contact, request)
                } else {
                    startReview(session.review(capsule), capsule)
                    directory.refreshHistory(onNewRequest)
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
        if (contents.incomingOpen) directory.reopen(request, ::openReview) else reviewAgain()
    }

    /** The "Review again" action of the host: prepares the kept capsule again, if there is one. */
    fun reviewAgain() {
        dismissMessage()
        if (persistent != null && contents.incomingOpen) {
            mutableState.value.incoming?.let { directory.reopen(it, ::openReview) }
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
     * Opens the pairing flow, which continues an unfinished pairing. The call does nothing while
     * the session has a contact, or while another screen is open.
     */
    fun startPairing() {
        if (mutableRoute.value != RequestRoute.Inbox || busy) return
        if (persistent == null) openPairing()
        else if (book.value != null) launchExclusive { beginPairing(persistent) }
    }

    private suspend fun beginPairing(engine: PersistentRequests) {
        val named = engine.hasIdentity()
        engine.beginPairing()
        val contacts = engine.contacts()
        currentCoroutineContext().ensureActive()
        mutableBook.value = null
        contents.clear()
        openPairing(contacts, named)
    }

    private fun restartPairing() {
        finishPairing()
        directory.unlock(authorizeDirectory, ::beginPairing)
    }

    /** [contacts] are the contacts for the question about the person. Only the flow keeps them. */
    private fun openPairing(contacts: List<SavedContact> = emptyList(), named: Boolean = false) {
        dismissMessage()
        if (mutableState.value.hasContact || mutableRoute.value != RequestRoute.Inbox) return
        mutableRoute.value =
            flows.pair(
                ::finishPairing,
                ::restartPairing,
                ::storageFailed,
                ::lockSession,
                contacts,
                deviceName.takeUnless { named },
            )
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
        launchExclusive { contents.deliver(persistent, mutableRoute, screen, share) }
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
        mutableState.update { it.copy(message = null, action = it.action + 1) }
    }

    /**
     * Ends the current screen with the back gesture or the close action. The review of a decision
     * that runs system prompts does not end, and a draft that the user signs does not end.
     */
    fun back() {
        when (val current = mutableRoute.value) {
            RequestRoute.Inbox -> Unit
            is RequestRoute.Review -> closeReview(current.flow.state.value)
            is RequestRoute.Pairing -> current.model.back()
            is RequestRoute.Proposal,
            is RequestRoute.Payment,
            is DetailsRoute -> if (!sending.value) mutableRoute.value = RequestRoute.Inbox
            is RequestRoute.History,
            is RequestRoute.Export,
            RequestRoute.Blocked,
            RequestRoute.Manage,
            is RequestRoute.Revoked,
            is RequestRoute.Result,
            is RequestRoute.Send -> mutableRoute.value = RequestRoute.Inbox
            RequestRoute.Check -> directory.closeCheck()
        }
    }

    /**
     * Ends the session and clears all that the model keeps: the host calls it in the background.
     */
    fun lock() {
        val lost = lossNotice()
        task?.cancel()
        task = null
        busy = false
        mutableSending.value = false
        recoveryKey.value = null
        deviceName.reset()
        directory.arrival.value = null
        mutableBook.value = null
        flows.stopReview()
        flows.stopPairing()
        lockSession()
        contents.clear()
        contents.forgetDeadlines()
        mutableRoute.value = RequestRoute.Inbox
        mutableState.update { it.copy(message = lost) }
    }

    /** What the user loses with a lock. A second lock keeps the text. */
    private fun lossNotice(): InboxMessage? =
        when {
            recoveryKey.value != null -> InboxMessage.RecoveryKeyLost
            flows.pausesPairing -> InboxMessage.PairingInterrupted
            else ->
                state.value.message?.takeIf {
                    it == InboxMessage.RecoveryKeyLost || it == InboxMessage.PairingInterrupted
                }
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
        val cancelled = error.failure == RequestFailure.Cancelled
        val screen = route.value
        flows.stopReview()
        if (cancelled && persistent != null && screen.isDraft) {
            contents.reload(persistent, book.value?.selected)
            currentCoroutineContext().ensureActive()
            if (contents.canSend && drafts.reopen(screen)) return
            mutableRoute.value = RequestRoute.Inbox
        } else {
            mutableRoute.value = RequestRoute.Inbox
            if (persistent == null) sync() else contents.reload(persistent, book.value?.selected)
        }
        mutableState.update { it.failed(error, message) }
    }

    private fun startReview(request: PreparedRequest, capsule: ByteArray) {
        contents.reviewing(request, capsule)
        openReview(request)
    }

    private fun openReview(request: PreparedRequest) {
        mutableRoute.value = flows.review(request) { onDecision(it, request) }
    }

    private fun onDecision(state: DecisionState, request: PreparedRequest) {
        when (state) {
            is DecisionState.Signed -> {
                contents.signed(state.answer.bytes)
                if (persistent != null) launchExclusive { directory.refreshHistory() }
            }
            is DecisionState.Failed -> {
                contents.incomingOpen = false
                if (persistent == null) {
                    if (state.failure == DecisionFailure.OutcomeUnknown) contents.clear()
                    scope.launch { sync(leaveRoute = false) }
                } else if (state.failure == DecisionFailure.OutcomeUnknown) {
                    lockSession()
                    contents.clear()
                    mutableBook.value = null
                    mutableState.update {
                        it.copy(checkHistoryAfterUnlock = true, historyRef = request.historyRef)
                    }
                } else launchExclusive { contents.reload(persistent, book.value?.selected) }
            }
            else -> Unit
        }
    }

    private fun closeReview(state: DecisionState) {
        if (state is DecisionState.Authorizing) return
        flows.stopReview()
        mutableRoute.value = RequestRoute.Inbox
        if (state == DecisionState.Expired) clearExpiredRequest()
    }

    internal fun expireIncoming(request: PreparedRequest, now: Instant) {
        if (route.value != RequestRoute.Inbox || state.value.incoming !== request) return
        if (now >= request.expiresAt) clearExpiredRequest(InboxMessage.Expired)
    }

    private fun clearExpiredRequest(notice: InboxMessage? = null) {
        contents.clear(mutableState.value.historyCount)
        if (persistent == null) refresh(notice)
        else book.value?.let { refreshAfterTask(it, notice) }
    }

    /** Shows the contacts again, if the pairing did not lock the session. */
    private fun finishPairing() {
        val end = flows.stopPairing()
        mutableRoute.value = RequestRoute.Inbox
        if (persistent == null) refresh()
        else if (!end.locked) launchExclusive { contents.reload(persistent, added = end.added) }
    }

    internal fun select(contact: SavedContact, opened: (() -> Unit)? = null) =
        directory.select(contact, opened)

    internal suspend fun resumeDirectory(selected: SavedContact?) =
        directory.resumeDirectory(selected)

    internal fun revoke(contact: SavedContact) = directory.revoke(contact)

    internal fun cancel() = directory.cancel()

    internal fun journal(contact: SavedContact? = null) = directory.journal(contact)

    internal fun clearHistory() = directory.clearHistory()

    internal fun exportRevocation() = directory.withBook {
        try {
            mutableRoute.value = RequestRoute.Export(RevocationText.encode(it.selfRevocation()))
        } catch (error: RequestException) {
            if (error.failure != RequestFailure.Cancelled) throw error
            fail(error, InboxMessage.PromptCancelled)
        }
    }

    internal val revocation = contents.revocation.asStateFlow()

    internal fun previewRevocation(event: ByteArray?) = directory.previewRevocation(event)

    internal fun dismissRevocation(preview: RevocationPreview) {
        contents.revocation.compareAndSet(preview, null)
    }

    internal fun applyRevocation(preview: RevocationPreview) = directory.applyRevocation(preview)

    internal fun restored() {
        lock()
        mutableState.update { it.copy(message = InboxMessage.Restored) }
    }

    private fun storageFailed() {
        lock()
        mutableState.update { it.copy(message = InboxMessage.StorageFailed) }
    }

    /** Returns false without a start while another operation runs. */
    internal fun launchExclusive(block: suspend () -> Unit): Boolean {
        if (busy) return false
        busy = true
        task = scope.launch {
            try {
                block()
                if (route.value.hasTools) directory.refreshHistory()
            } catch (_: RequestException) {
                if (isActive) storageFailed()
            } finally {
                if (isActive) busy = false
            }
        }
        return true
    }
}

internal val RequestRoute.isDraft: Boolean
    get() = this is RequestRoute.Proposal || this is RequestRoute.Payment || this is DetailsRoute

internal val Freshness.lifetime: Duration
    get() =
        when (this) {
            Freshness.Interactive -> Duration.ofMinutes(5)
            Freshness.Deferred -> Duration.ofHours(24)
        }
