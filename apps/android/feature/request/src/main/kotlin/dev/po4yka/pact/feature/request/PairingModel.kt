// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Immutable
import dev.po4yka.pact.core.ffi.PairingCode
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.QrParts
import dev.po4yka.pact.core.ffi.QrProgress
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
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

/** The number of exchanges of a pairing: the offers, then the introductions. */
internal const val EXCHANGES: Int = 2

/** Why a pairing stopped. In each case nothing was saved. */
enum class StopReason {
    /** The user said that the two codes are different. */
    Mismatch,

    /** The core did not accept the code that the phone scanned. */
    Code,

    /** A call failed for another reason. */
    Failure,
}

/** The step of the pairing flow that the screen shows (ADR-038, docs/DESIGN.md §5.4). */
sealed interface PairingStep {
    /** True while a lock of the session loses the work of both people. */
    val inProgress: Boolean
        get() = this != Start && this != Waiting && this !is Stopped

    /** The first screen: what the pairing does, and the "Start pairing" action. */
    data object Start : PairingStep

    /**
     * This phone shows its own code of [exchange] (1 or 2). [scanned] is true after this phone
     * scanned the code of the other phone: the comparison is ready and its code stays hidden.
     */
    data class Show(val exchange: Int, val scanned: Boolean) : PairingStep

    /** This phone scans the code of the other phone for [exchange]. */
    data class Scan(val exchange: Int) : PairingStep

    /** The comparison of [code]. */
    data class Compare(val code: PairingCode) : PairingStep

    /** The decision to add the contact, over the second comparison of [code]. */
    data class Confirm(val code: PairingCode) : PairingStep

    /** This phone saved the contact. The user waits for the other phone. */
    data object Waiting : PairingStep

    /** The pairing stopped for [reason]. */
    data class Stopped(val reason: StopReason) : PairingStep
}

/**
 * What the pairing screens show. The state keeps no key material: [part] is one text of a QR part.
 */
@Immutable
data class PairingState(
    val step: PairingStep = PairingStep.Start,
    /** The QR part that the [PairingStep.Show] step shows now, or null. */
    val part: String? = null,
    /** The progress of the scan of the [PairingStep.Scan] step. Null before the first part. */
    val progress: QrProgress? = null,
    /** True when the camera of the [PairingStep.Scan] step is not allowed. */
    val cameraDenied: Boolean = false,
    val stopping: Boolean = false,
)

/**
 * The state and the actions of the pairing flow of the trial path (ADR-038): two exchanges, each
 * with a QR code on each phone and a comparison of a code by two people, then the decision to add
 * the contact.
 *
 * The model takes no protocol decision. The Rust core checks each scanned message. The model
 * decides only the order of the steps, and it stops at the first error, because an error closes the
 * exchange of the core. The model calls [session] from [scope] and must run on the main thread.
 * [exit] ends the flow and returns to the inbox. The owner of the model calls [close] before it
 * drops the model.
 */
@Suppress("TooManyFunctions")
class PairingModel(
    private val session: RequestSession,
    private val scope: CoroutineScope,
    private val exit: () -> Unit,
    private val partIntervalMillis: Long = PART_INTERVAL_MILLIS,
    private val uncertain: () -> Unit = exit,
    private val restart: () -> Unit = exit,
    private val lockSession: () -> Unit = session::lock,
    internal val deviceName: DeviceNameDraft? = null,
) {
    private val mutableState = MutableStateFlow(PairingState())
    private var busy = false
    private var parts: QrParts? = null
    private var reader: QrReader? = null
    private var pending: PairingCode? = null
    private var ticker: Job? = null
    private var ignored = 0

    /** The state of the pairing. */
    val state: StateFlow<PairingState> = mutableState.asStateFlow()

    /** Starts the first exchange: makes the offer of this phone and shows its code. */
    fun start() {
        if (mutableState.value.step != PairingStep.Start || deviceName?.accept() == false) return
        launchExclusive { begin(1) }
    }

    /** Opens the scanner. The action of the "Scan the other code" button. */
    fun scan() {
        val step = mutableState.value.step
        if (step !is PairingStep.Show || step.scanned || busy) return
        val next =
            try {
                reader ?: session.qrReader(kind(step.exchange))
            } catch (_: RequestException) {
                stop(StopReason.Failure)
                return
            }
        ticker?.cancel()
        reader = next
        ignored = 0
        mutableState.value = PairingState(PairingStep.Scan(step.exchange))
    }

    /**
     * Shows the code of this phone again from the scan step, so the other phone can scan it first.
     * The reader keeps the parts that it read.
     */
    fun showCode() {
        val step = mutableState.value.step as? PairingStep.Scan
        if (step != null && !busy) show(step.exchange, scanned = false)
    }

    /** Gives one scanned text to the reader. The scanner calls it for each text that it reads. */
    fun onScanned(text: String) {
        val step = mutableState.value.step as? PairingStep.Scan
        val current = reader
        if (step != null && current != null && !busy) read(current, text, step.exchange)
    }

    private fun read(current: QrReader, text: String, exchange: Int) {
        val progress =
            try {
                current.receive(text)
            } catch (_: RequestException) {
                stop(StopReason.Failure)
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
                if (progress.complete) finishScan(exchange)
            }
        }
    }

    /**
     * Shows the count of [current] after an ignored text. The reader drops all parts after a wrong
     * message, so the progress line must not keep the old count. Returns false after a failure,
     * which stops the pairing.
     */
    private fun showReaderProgress(current: QrReader): Boolean {
        val now =
            try {
                current.progress()
            } catch (_: RequestException) {
                stop(StopReason.Failure)
                return false
            }
        val shown = now.takeIf { it.read > 0 }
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

    /** Opens the comparison: the user says that the other phone scanned the code of this phone. */
    fun otherScanned() {
        val step = mutableState.value.step as? PairingStep.Show
        val code = pending
        val ready = step?.scanned == true && !busy
        if (!ready || code == null) return
        ticker?.cancel()
        mutableState.value = PairingState(PairingStep.Compare(code))
    }

    /** The user says that the codes match. */
    fun codesMatch() {
        val step = mutableState.value.step as? PairingStep.Compare ?: return
        if (busy) return
        if (step.code.position < EXCHANGES) {
            launchExclusive { begin(2) }
        } else {
            mutableState.value = PairingState(PairingStep.Confirm(step.code))
        }
    }

    /** The user says that the codes are different: the pairing stops and the session ends. */
    fun codesDiffer() {
        if (mutableState.value.step !is PairingStep.Compare || busy) return
        stop(StopReason.Mismatch)
    }

    /** The user cancels the decision to add the contact and returns to the comparison. */
    fun cancelConfirm() {
        val step = mutableState.value.step as? PairingStep.Confirm ?: return
        if (busy) return
        mutableState.value = PairingState(PairingStep.Compare(step.code))
    }

    /** The user adds the contact: the core saves the link on this phone only. */
    fun add() {
        if (mutableState.value.step !is PairingStep.Confirm) return
        launchExclusive {
            try {
                session.pair()
                release()
                mutableState.value = PairingState(PairingStep.Waiting)
            } catch (error: RequestException) {
                stopExchange(error)
            }
        }
    }

    /** The user ends the wait: the flow ends and the inbox shows the contact. */
    fun done() {
        if (!scope.isActive || mutableState.value.step != PairingStep.Waiting) return
        release()
        exit()
    }

    fun keepPairing() {
        mutableState.value = mutableState.value.copy(stopping = false)
    }

    /** A persistent journal needs a new unlock before the next pairing attempt. */
    fun startAgain() {
        if (!scope.isActive || mutableState.value.step !is PairingStep.Stopped) return
        if (session is PersistentRequests) restart() else mutableState.value = PairingState()
    }

    /**
     * The back gesture. At the wait it is "Done". At each other step it abandons the pairing: the
     * session ends and the flow returns to the inbox. A started pairing needs a second call. While
     * a call runs, it does nothing.
     */
    fun back() {
        if (busy || !scope.isActive) return
        val current = mutableState.value
        when {
            current.step == PairingStep.Waiting -> done()
            current.step.inProgress && !current.stopping ->
                mutableState.value = current.copy(stopping = true)
            else -> {
                release()
                if (mutableState.value.step !is PairingStep.Stopped) lockSession()
                exit()
            }
        }
    }

    /** Drops the QR parts and the reader, and stops the cycle of the parts. */
    fun close() {
        release()
    }

    private fun kind(exchange: Int): QrKind =
        if (exchange == 1) QrKind.Offer else QrKind.Introduction

    private suspend fun begin(exchange: Int) {
        try {
            val bytes = if (exchange == 1) session.offer() else session.introduce()
            val next =
                try {
                    session.qrParts(kind(exchange), bytes)
                } finally {
                    bytes.fill(0)
                }
            release()
            parts = next
            show(exchange, scanned = false)
        } catch (error: RequestException) {
            stopExchange(error)
        }
    }

    private fun stopExchange(error: RequestException) {
        if (!scope.isActive) return
        if (error.failure == RequestFailure.OutcomeUnknown) {
            release()
            uncertain()
        } else stop(StopReason.Failure)
    }

    private fun show(exchange: Int, scanned: Boolean) {
        val current = parts ?: return
        val first = nextPart(current) ?: return
        mutableState.value = PairingState(PairingStep.Show(exchange, scanned), first)
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(partIntervalMillis)
                val next = nextPart(current) ?: break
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
            stop(StopReason.Failure)
            null
        }

    private fun finishScan(exchange: Int) {
        launchExclusive {
            val bytes =
                try {
                    reader?.message()
                } catch (_: RequestException) {
                    restartReader()
                    null
                }
            if (bytes != null) accept(exchange, bytes)
        }
    }

    /** Gives the scanned message to the core, then shows the code of this phone again. */
    private suspend fun accept(exchange: Int, bytes: ByteArray) {
        try {
            val code = if (exchange == 1) session.compare(bytes) else session.inspect(bytes)
            reader?.close()
            reader = null
            pending = code
            show(exchange, scanned = true)
        } catch (error: RequestException) {
            if (error.failure == RequestFailure.Rejected) stop(StopReason.Code)
            else stopExchange(error)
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
            stop(StopReason.Failure)
        }
    }

    /**
     * Stops the pairing for [reason] and locks the session at once. The session drops the exchange,
     * so its keys do not stay in memory while the user reads the stop screen.
     */
    private fun stop(reason: StopReason) {
        if (!scope.isActive) return
        release()
        lockSession()
        mutableState.value = PairingState(PairingStep.Stopped(reason))
    }

    private fun release() {
        ticker?.cancel()
        ticker = null
        parts?.close()
        parts = null
        reader?.close()
        reader = null
        pending = null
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
