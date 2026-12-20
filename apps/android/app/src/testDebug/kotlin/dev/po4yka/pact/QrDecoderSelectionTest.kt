// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The selection of the QR decoder (ADR-047): ML Kit with Google Play Services, else ZXing. */
class QrDecoderSelectionTest {
    private val frame = LumaFrame(ByteArray(4), 2, 2, 2)

    @Test
    fun aDeviceWithPlayServicesUsesMlKit() {
        assertEquals(QrDecoderKind.MlKit, qrDecoderKind(playServices = true))
    }

    @Test
    fun aDeviceWithoutPlayServicesUsesZxing() {
        assertEquals(QrDecoderKind.Zxing, qrDecoderKind(playServices = false))
    }

    @Test
    fun withoutPlayServicesMlKitDoesNotOpen() {
        val zxing = FakeDecoder("zxing")

        val decoder =
            openQrDecoder(
                playServices = false,
                mlKit = { error("ML Kit must not open without Google Play Services.") },
                zxing = { zxing },
            )

        assertSame(zxing, decoder)
        assertEquals("zxing", decoder.decode(frame))
    }

    @Test
    fun withPlayServicesMlKitReadsTheFrames() {
        val mlKit = FakeDecoder("ml kit")
        val decoder =
            openQrDecoder(
                playServices = true,
                mlKit = { mlKit },
                zxing = { error("ZXing must not open while ML Kit operates.") },
            )

        assertEquals("ml kit", decoder.decode(frame))
        assertEquals(QrDecoderKind.MlKit, (decoder as FallbackQrDecoder).kind)
        decoder.close()
        assertTrue(mlKit.closed)
    }

    @Test
    fun anMlKitThatCannotOpenGivesZxing() {
        val unopened =
            listOf<() -> QrDecoder>({ error("no model") }, { throw UnsatisfiedLinkError() })
        for (mlKit in unopened) {
            val decoder =
                openQrDecoder(playServices = true, mlKit = mlKit, zxing = { FakeDecoder("zxing") })

            assertEquals(QrDecoderKind.Zxing, (decoder as FallbackQrDecoder).kind)
            assertEquals("zxing", decoder.decode(frame))
        }
    }

    @Test
    fun anMlKitThatStopsGivesZxingForTheSameFrame() {
        val mlKit = FakeDecoder("ml kit", fails = true)
        val zxing = FakeDecoder("zxing")
        val decoder = openQrDecoder(playServices = true, mlKit = { mlKit }, zxing = { zxing })

        assertEquals("zxing", decoder.decode(frame))
        assertEquals(QrDecoderKind.Zxing, (decoder as FallbackQrDecoder).kind)
        assertTrue(mlKit.closed)
        decoder.close()
        assertTrue(zxing.closed)
    }

    @Test
    fun aClosedDecoderReadsNoFrame() {
        val mlKit = FakeDecoder("ml kit")
        val decoder =
            openQrDecoder(playServices = true, mlKit = { mlKit }, zxing = { FakeDecoder("zxing") })

        decoder.close()

        assertNull(decoder.decode(frame))
        assertTrue(mlKit.closed)
    }

    @Test
    fun aFailureOfTheFallbackGoesToTheAnalyzer() {
        val decoder =
            openQrDecoder(
                playServices = true,
                mlKit = { FakeDecoder("ml kit", fails = true) },
                zxing = { FakeDecoder("zxing", fails = true) },
            )

        assertThrows(QrDecoderUnavailable::class.java) { decoder.decode(frame) }
    }

    private class FakeDecoder(private val text: String, private val fails: Boolean = false) :
        QrDecoder {
        var closed = false

        override fun decode(frame: LumaFrame): String? =
            if (fails) throw QrDecoderUnavailable(IllegalStateException(text)) else text

        override fun close() {
            closed = true
        }
    }
}
