// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.graphics.ImageFormat
import android.graphics.Rect
import android.media.Image
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

/** The vector file of the core: the parts of an offer, as the screen of the other phone shows them. */
internal const val QR_VECTORS = "trial_qr_offer_parts.json"

/** The quiet zone of the pairing screen, in modules. */
private const val QUIET_ZONE = 4

/** The pixels of one module in the camera frame of the test. */
private const val MODULE_PIXELS = 3

/** The luminance of a dark and a light module. */
private const val DARK: Byte = 0x10
private const val LIGHT: Byte = 0xF0.toByte()

/** The extra bytes at the end of each row of a padded frame, as some cameras give them. */
internal const val ROW_PADDING = 48

/** The texts of the parts in the vector file of the core. */
internal fun vectorParts(json: String): List<String> =
    Regex(""""(UR:[^"]+)"""").findAll(json).map { it.groupValues[1] }.toList()

/**
 * The luminance plane of a camera frame that shows the QR image of [text], as the pairing screen
 * draws it. Each row has [padding] extra bytes of noise, and the last row has none, as in the planes
 * of CameraX.
 */
internal fun qrLumaFrame(text: String, padding: Int): LumaFrame {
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
    return LumaFrame(bytes, stride, side, side)
}

private class FramePlane(frame: LumaFrame) : ImageProxy.PlaneProxy {
    override val rowStride: Int = frame.rowStride
    override val pixelStride: Int = 1
    override val buffer: ByteBuffer = ByteBuffer.wrap(frame.bytes)
}

/** A camera frame of CameraX with the luminance plane [frame]. */
internal class FrameProxy(private val frame: LumaFrame) : ImageProxy {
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
