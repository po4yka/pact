// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrDecoderInterface
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrEncoderInterface
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeDecoder : TrialQrDecoderInterface, AutoCloseable {
    var failure: TrialException? = null
    var closed = false
    var resets = 0

    override fun receive(text: String): TrialQrProgress {
        failure?.let { throw it }
        return TrialQrProgress(1u, PARTS.toUInt(), false)
    }

    override fun message(): ByteArray? {
        failure?.let { throw it }
        return byteArrayOf(1)
    }

    override fun progress(): TrialQrProgress {
        failure?.let { throw it }
        return TrialQrProgress(0u, 0u, false)
    }

    override fun reset() {
        failure?.let { throw it }
        resets++
    }

    override fun close() {
        closed = true
    }
}

private class FakeEncoder : TrialQrEncoderInterface, AutoCloseable {
    var closed = false
    private var index = 0

    override fun nextPart(): String = "PART-${index++}"

    override fun total(): UInt = PARTS.toUInt()

    override fun close() {
        closed = true
    }
}

class TrialQrTest {
    @Test
    fun theReaderGivesTheProgressOfAnAcceptedPart() {
        val reader = TrialQrReader(FakeDecoder())

        assertEquals(QrProgress(1, PARTS, false), reader.receive("part"))
    }

    @Test
    fun theReaderIgnoresARejectedAndAStalePart() {
        val decoder = FakeDecoder()
        val reader = TrialQrReader(decoder)

        decoder.failure = TrialException.Rejected()
        assertNull(reader.receive("not a part"))
        decoder.failure = TrialException.Stale()
        assertNull(reader.receive("part of another transfer"))
    }

    @Test
    fun theReaderFailsOnEachOtherError() {
        val decoder = FakeDecoder().apply { failure = TrialException.InternalFailure() }
        val reader = TrialQrReader(decoder)

        val error = assertThrows(RequestException::class.java) { reader.receive("part") }

        assertEquals(RequestFailure.Internal, error.failure)
    }

    @Test
    fun aMessageErrorIsAFailureAndAMessageIsGivenAsIs() {
        val decoder = FakeDecoder()
        val reader = TrialQrReader(decoder)
        assertEquals(listOf<Byte>(1), reader.message()?.toList())

        decoder.failure = TrialException.Stale()
        val error = assertThrows(RequestException::class.java) { reader.message() }

        assertEquals(RequestFailure.Stale, error.failure)
    }

    @Test
    fun thePartsGiveTheTotalAndEachNextPartAndClose() {
        val encoder = FakeEncoder()
        val parts = TrialQrParts(encoder)

        assertEquals(PARTS, parts.total)
        assertEquals("PART-0", parts.next())
        assertEquals("PART-1", parts.next())
        parts.close()
        assertTrue(encoder.closed)
    }

    @Test
    fun theProgressComesFromTheCoreAndAnErrorIsAFailure() {
        val decoder = FakeDecoder()
        val reader = TrialQrReader(decoder)
        assertEquals(QrProgress(0, 0, false), reader.progress())

        decoder.failure = TrialException.InternalFailure()
        val error = assertThrows(RequestException::class.java) { reader.progress() }

        assertEquals(RequestFailure.Internal, error.failure)
    }

    @Test
    fun resetCallsTheCoreResetAndMapsAnError() {
        val decoder = FakeDecoder()
        val reader = TrialQrReader(decoder)

        reader.reset()
        assertEquals(1, decoder.resets)

        decoder.failure = TrialException.InternalFailure()
        val error = assertThrows(RequestException::class.java) { reader.reset() }

        assertEquals(RequestFailure.Internal, error.failure)
    }

    @Test
    fun closingTheReaderClosesTheDecoder() {
        val decoder = FakeDecoder()

        TrialQrReader(decoder).close()

        assertTrue(decoder.closed)
    }
}

private const val PARTS = 4
