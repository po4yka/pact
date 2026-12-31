// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.PairingChoice
import dev.po4yka.pact.core.ffi.PairingProgress
import dev.po4yka.pact.core.ffi.PairingStage
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.QrParts
import dev.po4yka.pact.core.ffi.QrProgress
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.pairingQrKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The time that one QR part stays on the screen. */
internal const val PART_INTERVAL_MILLIS: Long = 250

/** The number of ignored scans in a row, with no progress, after which the reader starts again. */
internal const val IGNORED_SCAN_LIMIT: Int = 20

/**
 * The state and the actions of the pairing in person on the trial path (ADR-049). The two phones
 * show five codes in turn. The iOS application has the same steps.
 *
 * The model takes no protocol decision: the Rust core checks each scanned message and saves each
 * step. The model shows the step that the core gives, also after a lock or a restart. A wrong code
 * or a cancelled prompt returns to the same step. While a call of the core runs, each other action
 * does nothing. The model calls [session] from [scope] and must run on the main thread. [exit] ends
 * the flow and returns to the inbox. The owner of the model calls [close] before it drops the
 * model.
 */
@Suppress("TooManyFunctions")
class PairingModel(
    private val session: RequestSession,
    private val scope: CoroutineScope,
    private val exit: () -> Unit,
    contacts: List<SavedContact> = emptyList(),
    private val partIntervalMillis: Long = PART_INTERVAL_MILLIS,
    private val uncertain: () -> Unit = exit,
    private val restart: () -> Unit = exit,
    private val lockSession: () -> Unit = session::lock,
    internal val deviceName: DeviceNameDraft? = null,
) {
    /** The answer to the question about the person. */
    internal val person = PairingPerson(contacts)

    private val mutableState = MutableStateFlow(PairingState())
    private var busy = false
    private var saved: PairingProgress? = null
    private var parts: QrParts? = null
    private var reader: QrReader? = null
    private var ticker: Job? = null
    private var ignored = 0

    /** The state of the pairing. */
    val state: StateFlow<PairingState> = mutableState.asStateFlow()

    /** True after this phone saved the contact. */
    private val completed: Boolean
        get() = saved?.stage == PairingStage.Complete

    /** True when a lock pauses the pairing: the journal has its step. */
    internal val pauses: Boolean
        get() = saved != null && mutableState.value.step.inProgress

    /**
     * The device ID of the contact that this pairing added. Null for a contact who has the same
     * phone as before.
     */
    internal val added: String?
        get() {
            val contact = saved?.contact ?: return null
            val samePhone = saved?.replacedName != null && saved?.blocksReplaced == false
            val remote =
                person.contacts.any { it.remote != null && it.deviceId == contact.deviceId }
            return contact.deviceId.takeUnless { samePhone || remote }
        }

    /** Continues a pairing that a lock or a restart interrupted. */
    fun resume() {
        if (mutableState.value.step != PairingStep.Start || saved != null) return
        launchExclusive {
            try {
                session.currentPairing()?.let { show(it) }
            } catch (error: RequestException) {
                fail(error)
            }
        }
    }

    /** "Show the first code": this phone starts the pairing. */
    fun start() {
        val choice = checkedChoice() ?: return
        launchExclusive { call(PairingNotice.Refused) { session.startPairing(choice) } }
    }

    /** "Scan the first code": the other phone starts the pairing. */
    fun join() {
        if (checkedChoice() != null) openReader(1)
    }

    /**
     * Opens the scanner. The action of the "Scan the other code" button. The reader of an earlier
     * scan of this step keeps its parts.
     */
    fun scan() {
        val step = mutableState.value.step
        if (step !is PairingStep.Show || step.saved || busy) return
        step.progress.shownCode?.let { openReader(it + 1) }
    }

    /**
     * Goes back from the scan step to the code of this phone, or to the start before the first
     * code. The reader keeps the parts that it read.
     */
    fun showCode() {
        if (mutableState.value.step !is PairingStep.Scan || busy) return
        val current = saved
        if (current == null) mutableState.value = PairingState() else show(current)
    }

    /** Gives one scanned text to the reader. The scanner calls it for each text that it reads. */
    fun onScanned(text: String) {
        val step = mutableState.value.step as? PairingStep.Scan
        val current = reader
        if (step != null && current != null && !busy) read(current, text, step.code)
    }

    private fun read(current: QrReader, text: String, code: Int) {
        val progress =
            try {
                current.receive(text)
            } catch (_: RequestException) {
                stop()
                return
            }
        when {
            progress == null -> {
                ignored++
                if (showReaderProgress(current) && ignored >= IGNORED_SCAN_LIMIT) restartReader()
            }
            else -> {
                ignored = 0
                mutableState.update { it.copy(progress = progress) }
                if (progress.complete) finishScan(code)
            }
        }
    }

    /**
     * Shows the count of [current] after an ignored text. The reader drops all parts after a wrong
     * message, so the progress line must not keep the old count. Returns false after a failure,
     * which stops the pairing.
     */
    private fun showReaderProgress(current: QrReader): Boolean {
        val shown =
            try {
                current.shownProgress()
            } catch (_: RequestException) {
                stop()
                return false
            }
        if (shown != mutableState.value.progress) {
            if (shown == null) ignored = 0
            mutableState.update { it.copy(progress = shown) }
        }
        return true
    }

    /** Records that the camera is not allowed. The scan step then shows the way to the settings. */
    fun cameraDenied() {
        if (mutableState.value.step is PairingStep.Scan) {
            mutableState.update { it.copy(cameraDenied = true) }
        }
    }

    /** Records that the user allowed the camera after a denial. The scan step shows it again. */
    fun cameraAllowed() {
        if (mutableState.value.step is PairingStep.Scan && mutableState.value.cameraDenied) {
            mutableState.update { it.copy(cameraDenied = false) }
        }
    }

    /**
     * The user confirms the step: this phone signs its messages. No scan can correct a step that
     * the core rejects here, so the pairing stops.
     */
    fun confirm() {
        if (mutableState.value.step !is PairingStep.Review) return
        launchExclusive {
            mutableState.update { it.copy(notice = null) }
            call(rejected = null) { session.confirmPairing() }
        }
    }

    /**
     * Ends the flow after the contact is saved. The core then drops the last code, so the other
     * phone cannot scan it any more.
     */
    fun done() {
        val step = mutableState.value.step
        if (!scope.isActive || !step.saved) return
        launchExclusive { leave(drop = step is PairingStep.Show) }
    }

    fun keepPairing() {
        mutableState.value = mutableState.value.copy(stopping = false)
    }

    /** "Continue pairing" after a stop. A persistent journal needs a new unlock before it. */
    fun startAgain() {
        if (!scope.isActive || mutableState.value.step != PairingStep.Stopped) return
        if (session is PersistentRequests) {
            restart()
        } else {
            saved = null
            mutableState.value = PairingState()
            resume()
        }
    }

    /**
     * The back gesture. It drops an unfinished pairing and returns to the inbox, and a started
     * pairing needs a second call. With the last code on the screen the pairing stays in the
     * journal, because the other phone possibly did not scan that code. While a call runs, it does
     * nothing.
     */
    fun back() {
        if (busy || !scope.isActive) return
        val current = mutableState.value
        val unfinished = pauses && !completed
        if (unfinished && !current.stopping) mutableState.value = current.copy(stopping = true)
        else launchExclusive { leave(drop = unfinished) }
    }

    /** Drops the QR parts and the reader, and stops the cycle of the parts. */
    fun close() {
        release()
    }

    private suspend fun leave(drop: Boolean) {
        try {
            if (drop) session.closePairing()
            release()
            exit()
        } catch (error: RequestException) {
            fail(error)
        }
    }

    /** The complete answer of the user, if this phone also has an accepted name. */
    private fun checkedChoice(): PairingChoice? {
        if (mutableState.value.step != PairingStep.Start || busy) return null
        mutableState.update { it.copy(notice = null) }
        return person.choice?.takeIf { deviceName?.accept() != false }
    }

    /**
     * Shows the step that [body] gives. After a cancelled prompt, shows the saved step again. The
     * same applies when the core rejects the call and [rejected] gives the reason.
     */
    private suspend fun call(rejected: PairingNotice?, body: suspend () -> PairingProgress) {
        try {
            show(body())
        } catch (error: RequestException) {
            val notice =
                when (error.failure) {
                    RequestFailure.Rejected -> rejected
                    RequestFailure.Unavailable -> PairingNotice.Refused.takeIf { saved == null }
                    RequestFailure.Cancelled -> PairingNotice.Cancelled
                    RequestFailure.BiometricKeyEnded -> PairingNotice.BiometricKeyEnded
                    RequestFailure.BiometricKeyUnreadable -> PairingNotice.BiometricKeyUnreadable
                    else -> null
                }
            if (notice == null) fail(error) else showAgain(notice)
        }
    }

    private suspend fun showAgain(notice: PairingNotice) {
        try {
            val current = session.currentPairing()
            if (current != null) {
                show(current, notice)
            } else if (saved == null) {
                release()
                mutableState.value = PairingState(notice = notice)
            } else {
                stop()
            }
        } catch (error: RequestException) {
            fail(error)
        }
    }

    /** Shows a step of the core. */
    private fun show(current: PairingProgress, notice: PairingNotice? = null) {
        if (saved?.repeats(current) != true) release()
        saved = current
        val code = current.shownCode
        when {
            current.stage == PairingStage.Review || current.stage == PairingStage.Finish ->
                mutableState.value = PairingState(PairingStep.Review(current), notice)
            code == null -> mutableState.value = PairingState(PairingStep.Added(current), notice)
            else -> cycle(current, code, notice)
        }
    }

    private fun cycle(current: PairingProgress, code: Int, notice: PairingNotice?) {
        val shown =
            try {
                parts ?: session.qrParts(pairingQrKind(code), current.packet)
            } catch (_: RequestException) {
                stop()
                return
            }
        parts = shown
        val first = nextPart(shown) ?: return
        mutableState.value = PairingState(PairingStep.Show(current), notice, first)
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(partIntervalMillis)
                val next = nextPart(shown) ?: break
                mutableState.update {
                    if (it.step is PairingStep.Show) it.copy(part = next) else it
                }
            }
        }
    }

    /** The next part of [current], or null after a failure, which stops the pairing. */
    private fun nextPart(current: QrParts): String? =
        try {
            current.next()
        } catch (_: RequestException) {
            stop()
            null
        }

    private fun openReader(code: Int) {
        try {
            val next = reader ?: session.qrReader(pairingQrKind(code))
            ticker?.cancel()
            reader = next
            ignored = 0
            mutableState.value =
                PairingState(PairingStep.Scan(code), progress = next.shownProgress())
        } catch (_: RequestException) {
            stop()
        }
    }

    private fun finishScan(code: Int) {
        launchExclusive {
            val bytes =
                try {
                    reader?.message()
                } catch (_: RequestException) {
                    restartReader()
                    null
                }
            if (bytes != null) accept(code, bytes)
        }
    }

    /** Gives the scanned message to the core, which checks it. */
    private suspend fun accept(code: Int, bytes: ByteArray) {
        reader?.close()
        reader = null
        val choice = person.choice
        try {
            if (code > 1) {
                val rejected = if (code == 2) PairingNotice.Offer else PairingNotice.Code
                call(rejected) { session.receivePairing(bytes) }
            } else if (choice != null) {
                call(PairingNotice.Person) { session.joinPairing(choice, bytes) }
            }
        } finally {
            bytes.fill(0)
        }
    }

    /** Drops the parts of the reader with the core `reset()`, so the scan starts again. */
    private fun restartReader() {
        val current = reader ?: return
        ignored = 0
        try {
            current.reset()
            mutableState.update { it.copy(progress = null) }
        } catch (_: RequestException) {
            stop()
        }
    }

    private fun fail(error: RequestException) {
        if (!scope.isActive) return
        if (error.failure == RequestFailure.OutcomeUnknown) {
            release()
            uncertain()
        } else stop()
    }

    /**
     * Stops the flow on this screen and locks the session at once, because the state of its
     * exchange is not known. The journal keeps the last step.
     */
    private fun stop() {
        if (!scope.isActive) return
        release()
        lockSession()
        mutableState.value = PairingState(PairingStep.Stopped)
    }

    private fun release() {
        ticker?.cancel()
        ticker = null
        parts?.close()
        parts = null
        reader?.close()
        reader = null
        ignored = 0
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

/** The progress line shows no count before the first part. */
internal fun QrReader.shownProgress(): QrProgress? = progress().takeIf { it.read > 0 }
