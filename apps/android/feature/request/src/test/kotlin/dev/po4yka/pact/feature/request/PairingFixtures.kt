// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.OperationId
import dev.po4yka.pact.core.ffi.PairingChoice
import dev.po4yka.pact.core.ffi.PairingPermission
import dev.po4yka.pact.core.ffi.PairingProgress
import dev.po4yka.pact.core.ffi.PairingStage
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.QrParts
import dev.po4yka.pact.core.ffi.QrProgress
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SignedAnswer
import kotlinx.collections.immutable.toImmutableList

private const val FAKE_PARTS = 3

/** A text that the fake reader takes as a part that gives a wrong message. */
internal const val CORRUPT_PART = "corrupt"
private const val FAKE_QR_SIZE = 29

/** The tag of the placeholder that stands for the camera in the screen tests. */
internal const val SCANNER_TAG = "scanner"

/** The scanner slot of the screen tests: a plain box with a test tag. */
internal val PLACEHOLDER_SCANNER: PairingScanner = { _, _, modifier ->
    Box(modifier.testTag(SCANNER_TAG).background(Color.DarkGray))
}

/** A grid with a pattern that depends on [text]. It is not a valid QR code. */
internal fun fakeQrMatrix(text: String): QrMatrix =
    QrMatrix(
        FAKE_QR_SIZE,
        BooleanArray(FAKE_QR_SIZE * FAKE_QR_SIZE) { (it * 7 + text.length) % 3 == 0 },
    )

/** The device name of the other phone in the fixtures. */
internal const val PEER_DEVICE_NAME: String = "Pixel 10"

private const val FIRST_PROMPTS = 4
private const val SECOND_PROMPTS = 2

private val DEFERRABLE =
    setOf(
        RequestKind.ContactCheck,
        RequestKind.ClaimConfirmation,
        RequestKind.DetailsConfirmation,
        RequestKind.PaymentOpinion,
    )

/** The permissions of the trial path: a request that changes no device can wait 24 hours. */
internal val PAIRING_RIGHTS =
    RequestKind.entries.map { PairingPermission(it, it in DEFERRABLE) }.toImmutableList()

/** A step of the core, with the packet of its code from the phone [id]. */
internal fun pairingProgress(
    stage: PairingStage,
    initiator: Boolean = true,
    id: String = "A",
    replacedName: String? = null,
    blocksReplaced: Boolean = false,
    contact: SavedContact? = null,
): PairingProgress {
    fun step(packet: ByteArray) =
        PairingProgress(
            initiator = initiator,
            stage = stage,
            packet = packet,
            peerName = PEER_DEVICE_NAME.takeUnless { initiator && stage == PairingStage.Offer },
            peerVerified =
                stage >= PairingStage.Finish || (!initiator && stage != PairingStage.Offer),
            replacedName = replacedName,
            blocksReplaced = blocksReplaced,
            permissions = PAIRING_RIGHTS,
            prompts =
                when {
                    stage == PairingStage.Finish -> SECOND_PROMPTS
                    initiator -> FIRST_PROMPTS
                    else -> FIRST_PROMPTS + SECOND_PROMPTS
                },
            contact = contact,
        )
    val code = step(ByteArray(0)).shownCode ?: return step(ByteArray(0))
    return step("$id$code".toByteArray())
}

/** The parts of the fake transport: "kind|packet|index". The parts cycle without end. */
private class FakeParts(private val kind: QrKind, private val sender: String) : QrParts {
    private var index = 0
    var closed = false

    override val total: Int = FAKE_PARTS

    override fun next(): String = "$kind|$sender|${index++ % FAKE_PARTS}"

    override fun close() {
        closed = true
    }
}

/**
 * The reader of the fake transport. It takes the sender of its first part. It ignores a text of
 * another kind or another sender, and each part after the last. The text [CORRUPT_PART] acts as a
 * part that gives a wrong message: like the core, the reader ignores it and starts again.
 */
private class FakeReader(private val kind: QrKind, private val failProgress: () -> Boolean) :
    QrReader {
    private val read = mutableSetOf<Int>()
    private var sender: String? = null
    var closed = false
    var resets = 0

    override fun receive(text: String): QrProgress? {
        if (text == CORRUPT_PART) {
            read.clear()
            sender = null
            return null
        }
        val fields = text.split('|')
        val accepted =
            fields.size == 3 &&
                fields[0] == kind.name &&
                (sender == null || sender == fields[1]) &&
                read.size < FAKE_PARTS
        return if (accepted) {
            sender = fields[1]
            read += fields[2].toInt()
            progress()
        } else null
    }

    override fun progress(): QrProgress =
        if (failProgress()) throw RequestException(RequestFailure.Internal)
        else QrProgress(read.size, if (read.isEmpty()) 0 else FAKE_PARTS, read.size == FAKE_PARTS)

    override fun message(): ByteArray? =
        if (read.size == FAKE_PARTS) sender?.toByteArray() else null

    override fun reset() {
        resets++
        read.clear()
        sender = null
    }

    override fun close() {
        closed = true
    }
}

/**
 * A device with the fake pairing transport and a fake core. The core saves each step: a lock or an
 * error loses nothing. A packet is the sender and the number of its code, for example "A1".
 */
@Suppress("TooManyFunctions") // One function for each call of the RequestSession API.
internal class PairingSession(private val id: String) : RequestSession {
    val calls = mutableListOf<String>()
    val choices = mutableListOf<PairingChoice>()
    var locks = 0
    var paired = 0
    var contact: String? = null
    var rejectPeer = false

    /** The failure of the next start or confirmation. */
    var refusal: RequestFailure? = null

    /** The contact of the last step, and the name of a contact that keeps its phone. */
    var added: SavedContact? = null
    var changedName: String? = null
    var cancelPrompt = false
    var failOn: String? = null
    var uncertainCommit = false
    var readersMade = 0
    var failReaderProgress = false
    val readerResets: Int
        get() = readers.sumOf { it.resets }

    /** The saved step of the fake core. */
    var saved: PairingProgress? = null
    private var peer: String? = null
    private val parts = mutableListOf<FakeParts>()
    private val readers = mutableListOf<FakeReader>()

    val allPartsClosed: Boolean
        get() = parts.all { it.closed }

    val allReadersClosed: Boolean
        get() = readers.all { it.closed }

    private fun enter(name: String) {
        calls += name
        if (failOn == name) {
            failOn = null
            throw RequestException(RequestFailure.Internal)
        }
    }

    private fun refuse() {
        val failure = refusal ?: return
        refusal = null
        throw RequestException(failure)
    }

    private fun keep(stage: PairingStage, initiator: Boolean): PairingProgress =
        pairingProgress(
                stage,
                initiator,
                id,
                changedName,
                contact = added.takeIf { stage == PairingStage.Complete },
            )
            .also { saved = it }

    private fun accept(packet: ByteArray, code: Int) {
        val text = packet.decodeToString()
        val sender = text.dropLast(1)
        if (rejectPeer || text != "$sender$code" || sender != (peer ?: sender)) {
            throw RequestException(RequestFailure.Rejected)
        }
        peer = sender
    }

    private fun add() {
        paired++
        contact = peer
        peer = null
        if (uncertainCommit) throw RequestException(RequestFailure.OutcomeUnknown)
    }

    override suspend fun contact(): String? = contact

    override var deviceName = "Test phone"

    override fun normalizedDeviceName(name: String): String? = name.trim().ifEmpty { null }

    override suspend fun currentPairing(): PairingProgress? {
        enter("current")
        return saved
    }

    override suspend fun startPairing(choice: PairingChoice): PairingProgress {
        enter("start")
        refuse()
        if (saved != null) throw RequestException(RequestFailure.Stale)
        choices += choice
        peer = null
        return keep(PairingStage.Offer, initiator = true)
    }

    override suspend fun joinPairing(choice: PairingChoice, packet: ByteArray): PairingProgress {
        enter("join")
        if (saved != null) throw RequestException(RequestFailure.Stale)
        peer = null
        accept(packet, 1)
        choices += choice
        return keep(PairingStage.Offer, initiator = false)
    }

    override suspend fun receivePairing(packet: ByteArray): PairingProgress {
        enter("receive")
        val step = saved ?: throw RequestException(RequestFailure.Stale)
        accept(packet, (step.shownCode ?: 0) + 1)
        return when {
            step.stage == PairingStage.Offer -> keep(PairingStage.Review, step.initiator)
            step.initiator -> keep(PairingStage.Finish, initiator = true)
            else ->
                keep(PairingStage.Complete, initiator = false).also {
                    saved = null
                    add()
                }
        }
    }

    override suspend fun confirmPairing(): PairingProgress {
        enter("confirm")
        refuse()
        if (cancelPrompt) {
            cancelPrompt = false
            throw RequestException(RequestFailure.Cancelled)
        }
        val step = saved ?: throw RequestException(RequestFailure.Stale)
        return if (step.stage == PairingStage.Finish)
            keep(PairingStage.Complete, initiator = true).also { add() }
        else keep(PairingStage.Confirmation, step.initiator)
    }

    override suspend fun closePairing() {
        enter("close")
        saved = null
        peer = null
    }

    override fun qrParts(kind: QrKind, bytes: ByteArray): QrParts =
        FakeParts(kind, bytes.decodeToString()).also { parts += it }

    override fun qrReader(kind: QrKind): QrReader {
        readersMade++
        return FakeReader(kind) { failReaderProgress }.also { readers += it }
    }

    override fun lock() {
        locks++
        contact = null
    }

    override suspend fun request(): ByteArray = throw RequestException(RequestFailure.Unavailable)

    override suspend fun review(capsule: ByteArray): PreparedRequest =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun accept(reply: ByteArray): ResponseResult =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun decide(
        operationId: OperationId,
        decision: Decision,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer = throw DecisionException(DecisionFailure.Unavailable)
}
