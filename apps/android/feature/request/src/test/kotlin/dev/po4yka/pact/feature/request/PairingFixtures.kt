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
import dev.po4yka.pact.core.ffi.PairingCode
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.QrParts
import dev.po4yka.pact.core.ffi.QrProgress
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.SignedAnswer
import java.util.Locale
import kotlinx.collections.immutable.toImmutableList

private const val FAKE_PARTS = 3

/** A text that the fake reader takes as a part that gives a wrong message. */
internal const val CORRUPT_PART = "corrupt"
private const val FAKE_GROUPS = 16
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

/** A comparison of [position] with sixteen groups of eight characters. */
internal fun pairingCode(position: Int): PairingCode =
    PairingCode(
        position,
        2,
        List(FAKE_GROUPS) { String.format(Locale.ROOT, "AB%d%05d", position, it * 1_103) }
            .toImmutableList(),
        PEER_DEVICE_NAME,
    )

/** The device name of the other phone in the fixtures. */
internal const val PEER_DEVICE_NAME: String = "Pixel 10"

/** The parts of the fake transport: "kind|sender|index". The parts cycle without end. */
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
        if (read.size == FAKE_PARTS) "$sender:$kind".toByteArray() else null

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
 * A device with the fake pairing transport. It checks the order of the core: each call needs the
 * stage that the call before it made, and each error closes the exchange. The code is the same on
 * both devices of a pairing.
 */
internal class PairingSession(private val id: String) : RequestSession {
    val calls = mutableListOf<String>()
    var locks = 0
    var paired = 0
    var contact: String? = null
    var rejectPeer = false
    var failOn: String? = null
    var uncertainCommit = false
    var readersMade = 0
    var failReaderProgress = false
    val readerResets: Int
        get() = readers.sumOf { it.resets }

    private var stage = 0
    private var peer: String? = null
    private val parts = mutableListOf<FakeParts>()
    private val readers = mutableListOf<FakeReader>()

    val allPartsClosed: Boolean
        get() = parts.all { it.closed }

    val allReadersClosed: Boolean
        get() = readers.all { it.closed }

    private fun enter(name: String, needs: Int) {
        calls += name
        if (failOn == name) {
            failOn = null
            stage = 0
            throw RequestException(RequestFailure.Internal)
        }
        if (stage != needs) {
            stage = 0
            throw RequestException(RequestFailure.Stale)
        }
    }

    private fun reject(): Nothing {
        stage = 0
        throw RequestException(RequestFailure.Rejected)
    }

    private fun code(position: Int): PairingCode {
        val key = listOf(id, checkNotNull(peer)).sorted().joinToString("")
        return PairingCode(
            position,
            2,
            List(FAKE_GROUPS) { String.format(Locale.ROOT, "$key$position%05d", it * 1_103) }
                .toImmutableList(),
            PEER_DEVICE_NAME,
        )
    }

    override suspend fun contact(): String? = contact

    override var deviceName = "Test phone"

    override fun normalizedDeviceName(name: String): String? = name.trim().ifEmpty { null }

    override suspend fun offer(): ByteArray {
        enter("offer", 0)
        stage = 1
        return "$id:Offer".toByteArray()
    }

    override suspend fun compare(peer: ByteArray): PairingCode {
        enter("compare", 1)
        if (rejectPeer) reject()
        this.peer = peer.decodeToString().substringBefore(':')
        stage = 2
        return code(1)
    }

    override suspend fun introduce(): ByteArray {
        enter("introduce", 2)
        stage = 3
        return "$id:Introduction".toByteArray()
    }

    override suspend fun inspect(introduction: ByteArray): PairingCode {
        enter("inspect", 3)
        if (rejectPeer) reject()
        stage = 4
        return code(2)
    }

    override suspend fun pair() {
        enter("pair", 4)
        paired++
        contact = peer
        stage = 0
        if (uncertainCommit) throw RequestException(RequestFailure.OutcomeUnknown)
    }

    override fun qrParts(kind: QrKind, bytes: ByteArray): QrParts =
        FakeParts(kind, bytes.decodeToString().substringBefore(':')).also { parts += it }

    override fun qrReader(kind: QrKind): QrReader {
        readersMade++
        return FakeReader(kind) { failReaderProgress }.also { readers += it }
    }

    override fun lock() {
        locks++
        stage = 0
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
