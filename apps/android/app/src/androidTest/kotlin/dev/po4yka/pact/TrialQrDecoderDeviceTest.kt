// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two QR decoders of the debug scanner on a device (ADR-047). ML Kit has a native library and a
 * bundled model, so a JVM test cannot run it. The frames are the QR images of the parts in the
 * vectors of the core, as `TrialQrScanTest` draws them for ZXing.
 */
@RunWith(AndroidJUnit4::class)
class TrialQrDecoderDeviceTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private val parts: List<String> =
        InstrumentationRegistry.getInstrumentation().context.assets.open(QR_VECTORS).use {
            vectorParts(it.reader().readText())
        }

    @Test
    fun mlKitReadsEachPartOfTheCore() {
        assertTrue(parts.size >= 2)
        MlKitQrDecoder(app).use { decoder ->
            for (part in parts) {
                assertEquals(part, decoder.decode(qrLumaFrame(part, padding = 0)))
                assertEquals(part, decoder.decode(qrLumaFrame(part, padding = ROW_PADDING)))
            }
        }
    }

    @Test
    fun mlKitGivesNullForAFrameWithNoCode() {
        val blank = LumaFrame(ByteArray(640 * 480) { 0x7F }, 640, 640, 480)

        MlKitQrDecoder(app).use { assertNull(it.decode(blank)) }
    }

    @Test
    fun zxingReadsEachPartOfTheCore() {
        ZxingQrDecoder().use { decoder ->
            for (part in parts) {
                assertEquals(part, decoder.decode(qrLumaFrame(part, padding = ROW_PADDING)))
            }
        }
    }

    @Test
    fun theAnalyzerOpensTheDecoderOfTheDeviceOnItsThread() {
        val expected = qrDecoderKind(app.hasPlayServices())
        val worker = Executors.newSingleThreadExecutor()
        var kind: QrDecoderKind? = null
        val texts = mutableListOf<String>()
        val analyzer =
            QrAnalyzer({
                app.openQrDecoder().also {
                    kind = (it as? FallbackQrDecoder)?.kind ?: QrDecoderKind.Zxing
                }
            }) {
                texts += it
            }

        worker
            .submit {
                analyzer.analyze(FrameProxy(qrLumaFrame(parts.first(), padding = 0)))
                analyzer.close()
            }
            .get(SCAN_SECONDS, TimeUnit.SECONDS)
        worker.shutdown()

        Log.i(TAG, "Analyzer decoder: $kind")
        assertEquals(expected, kind)
        assertEquals(listOf(parts.first()), texts)
    }

    @Test
    fun theDeviceDecoderFollowsPlayServices() {
        val expected = qrDecoderKind(app.hasPlayServices())

        app.openQrDecoder().use { decoder ->
            val kind = (decoder as? FallbackQrDecoder)?.kind ?: QrDecoderKind.Zxing
            Log.i(TAG, "Google Play Services: ${app.hasPlayServices()}, decoder: $kind")
            assertEquals(expected, kind)
            assertEquals(parts.first(), decoder.decode(qrLumaFrame(parts.first(), padding = 0)))
        }
    }
}

private const val TAG = "TrialQrDecoderTest"

private const val SCAN_SECONDS = 20L
