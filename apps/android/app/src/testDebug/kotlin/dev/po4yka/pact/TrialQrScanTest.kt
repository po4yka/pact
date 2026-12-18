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

/**
 * The vector file of the core: the parts of an offer, as the screen of the other phone shows them.
 */
private const val VECTORS = "crates/pact-trial/vectors/trial_qr_offer_parts.json"

/** The quiet zone of the pairing screen, in modules. */
private const val QUIET_ZONE = 4

/** The pixels of one module in the camera frame of the test. */
private const val MODULE_PIXELS = 3

/** The luminance of a dark and a light module. */
private const val DARK: Byte = 0x10
private const val LIGHT: Byte = 0xF0.toByte()

/** The extra bytes at the end of each row of a padded frame, as some cameras give them. */
private const val ROW_PADDING = 48

/**
 * The QR image of the pairing screen, read back with the scanner of the debug build. The parts come
 * from the core encoder, and a core test reads the same parts with the core decoder. So the core,
 * the QR grid, and the ZXing scanner agree on each text.
 */
class TrialQrScanTest {
    @Test
    fun eachPartOfTheCoreReadsBackFromItsQrImage() {
        val parts = vectorParts()
        assertTrue(parts.size >= 2)
        for (part in parts) {
            assertEquals(listOf(part), scan(listOf(frame(part, padding = 0))))
        }
    }

    @Test
    fun theScannerReadsAFrameWithPaddedRows() {
        val part = vectorParts().first()

        assertEquals(listOf(part), scan(listOf(frame(part, padding = ROW_PADDING))))
    }

    @Test
    fun theScannerGivesATextOnceForFramesInARow() {
        val (first, second) = vectorParts()

        val texts =
            scan(
                listOf(
                    frame(first, padding = 0),
                    frame(first, padding = ROW_PADDING),
                    frame(second, padding = 0),
                ),
            )

        assertEquals(listOf(first, second), texts)
    }

    private fun scan(frames: List<Frame>): List<String> {
        val texts = mutableListOf<String>()
        val analyzer = QrAnalyzer { texts += it }
        frames.forEach { analyzer.analyze(it.proxy()) }
        assertTrue(frames.all { it.closed })
        return texts
    }

    /**
     * The luminance plane of a camera frame that shows the QR image of [text]. Each row has
     * [padding] extra bytes of noise, and the last row has none, as in the planes of CameraX.
     */
    private fun frame(text: String, padding: Int): Frame {
        val matrix = qrMatrix(text)
        val side = (matrix.size + 2 * QUIET_ZONE) * MODULE_PIXELS
        val stride = side + padding
        val bytes = ByteArray(stride * (side - 1) + side) { if (it % 2 == 0) DARK else LIGHT }
        for (y in 0 until side) {
            for (x in 0 until side) {
                val column = x / MODULE_PIXELS - QUIET_ZONE
                val row = y / MODULE_PIXELS - QUIET_ZONE
                val inside = column in 0 until matrix.size && row in 0 until matrix.size
                bytes[y * stride + x] = if (inside && matrix[column, row]) DARK else LIGHT
            }
        }
        return Frame(ByteBuffer.wrap(bytes), stride, side)
    }

    private fun vectorParts(): List<String> {
        val start = File(checkNotNull(System.getProperty("user.dir"))).absoluteFile
        val file =
            generateSequence(start) { it.parentFile }
                .map { File(it, VECTORS) }
                .firstOrNull { it.isFile } ?: error("$VECTORS is not in a parent of $start.")
        return Regex(""""(UR:[^"]+)"""").findAll(file.readText()).map { it.groupValues[1] }.toList()
    }
}

/** A luminance plane of [side] x [side] pixels with [stride] bytes for each row. */
private class Frame(val buffer: ByteBuffer, val stride: Int, val side: Int) {
    var closed = false

    fun proxy(): ImageProxy = FrameProxy(this)
}

private class FramePlane(frame: Frame) : ImageProxy.PlaneProxy {
    override val rowStride: Int = frame.stride
    override val pixelStride: Int = 1
    override val buffer: ByteBuffer = frame.buffer
}

private class FrameProxy(private val frame: Frame) : ImageProxy {
    override val format: Int = ImageFormat.YUV_420_888
    override val height: Int = frame.side
    override val width: Int = frame.side

    override val cropRect: Rect
        get() = error("The analyzer does not read the crop.")

    override fun setCropRect(rect: Rect?) = error("The analyzer does not set the crop.")

    override fun getPlanes(): Array<ImageProxy.PlaneProxy> = arrayOf(FramePlane(frame))

    override fun getImageInfo(): ImageInfo = error("The analyzer does not read the image info.")

    @ExperimentalGetImage override fun getImage(): Image? = null

    override fun close() {
        frame.closed = true
    }
}
