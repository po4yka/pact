// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.graphics.ImageFormat
import android.graphics.Rect
import android.media.Image
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import java.io.File
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The vector file of the core, from the root of the repository. */
private const val VECTORS = "crates/pact-trial/vectors/$QR_VECTORS"

/**
 * The QR image of the pairing screen, read back with the ZXing decoder of the debug build. The
 * parts come from the core encoder, and a core test reads the same parts with the core decoder. So
 * the core, the QR grid, and the ZXing scanner agree on each text. `TrialQrDecoderDeviceTest` does
 * the same check for ML Kit on a device.
 */
class TrialQrScanTest {
    @Test
    fun eachPartOfTheCoreReadsBackFromItsQrImage() {
        val parts = jvmVectorParts()
        assertTrue(parts.size >= 2)
        for (part in parts) {
            assertEquals(listOf(part), scan(listOf(qrLumaFrame(part, padding = 0))))
        }
    }

    @Test
    fun theScannerReadsAFrameWithPaddedRows() {
        val part = jvmVectorParts().first()

        assertEquals(listOf(part), scan(listOf(qrLumaFrame(part, padding = ROW_PADDING))))
    }

    @Test
    fun theScannerGivesATextOnceForFramesInARow() {
        val (first, second) = jvmVectorParts()

        val texts =
            scan(
                listOf(
                    qrLumaFrame(first, padding = 0),
                    qrLumaFrame(first, padding = ROW_PADDING),
                    qrLumaFrame(second, padding = 0),
                ),
            )

        assertEquals(listOf(first, second), texts)
    }

    @Test
    fun theZxingDecoderReadsEachPartOfTheCore() {
        ZxingQrDecoder().use { decoder ->
            for (part in jvmVectorParts()) {
                assertEquals(part, decoder.decode(qrLumaFrame(part, padding = ROW_PADDING)))
            }
        }
    }

    @Test
    fun theZxingDecoderGivesNullForAFrameWithNoCode() {
        val blank = LumaFrame(ByteArray(64 * 64) { 0x7F }, 64, 64, 64)

        ZxingQrDecoder().use { assertEquals(null, it.decode(blank)) }
    }

    private fun scan(frames: List<LumaFrame>): List<String> {
        val texts = mutableListOf<String>()
        val analyzer = QrAnalyzer(ZxingQrDecoder()) { texts += it }
        val proxies = frames.map(::FrameProxy)
        proxies.forEach(analyzer::analyze)
        assertTrue(proxies.all { it.closed })
        return texts
    }

    private fun jvmVectorParts(): List<String> {
        val start = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        val file =
            generateSequence(start) { it.parentFile }
                .map { File(it, VECTORS) }
                .firstOrNull { it.isFile } ?: error("$VECTORS is not in a parent of $start.")
        return vectorParts(file.readText())
    }
}

private class FramePlane(frame: LumaFrame) : ImageProxy.PlaneProxy {
    override val rowStride: Int = frame.rowStride
    override val pixelStride: Int = 1
    override val buffer: ByteBuffer = ByteBuffer.wrap(frame.bytes)
}

/** A camera frame of CameraX with the luminance plane [frame]. */
private class FrameProxy(private val frame: LumaFrame) : ImageProxy {
    var closed = false

    override val format: Int = ImageFormat.YUV_420_888
    override val height: Int = frame.height
    override val width: Int = frame.width

    override val cropRect: Rect
        get() = error("The analyzer does not read the crop.")

    override fun setCropRect(rect: Rect?) = error("The analyzer does not set the crop.")

    override fun getPlanes(): Array<ImageProxy.PlaneProxy> = arrayOf(FramePlane(frame))

    override fun getImageInfo(): ImageInfo = error("The analyzer does not read the image info.")

    @ExperimentalGetImage override fun getImage(): Image? = null

    override fun close() {
        closed = true
    }
}
