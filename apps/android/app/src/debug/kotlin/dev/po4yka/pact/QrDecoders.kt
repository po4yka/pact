// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The luminance plane of one camera frame: [width] x [height] pixels, [rowStride] bytes for each
 * row. The last row can be shorter than [rowStride].
 */
internal class LumaFrame(
    val bytes: ByteArray,
    val rowStride: Int,
    val width: Int,
    val height: Int,
)

/**
 * Reads the text of a QR code in a frame (ADR-047, debug builds only). One decoder reads on one
 * thread at a time.
 */
internal interface QrDecoder : AutoCloseable {
    /**
     * Returns the text of a QR code in [frame], or null if the frame has no QR code that the
     * decoder can read.
     *
     * @throws QrDecoderUnavailable when the decoder cannot read frames any more.
     */
    fun decode(frame: LumaFrame): String?

    override fun close() = Unit
}

/** The decoder cannot operate, for example because its native library or model did not load. */
internal class QrDecoderUnavailable(cause: Throwable) : Exception(cause)

/** The two decoders of the scanner. */
internal enum class QrDecoderKind {
    /** ML Kit barcode scanning with the bundled model. */
    MlKit,

    /** ZXing core, in Java. */
    Zxing,
}

/** ML Kit is the primary decoder on a device with Google Play Services; ZXing is the fallback. */
internal fun qrDecoderKind(playServices: Boolean): QrDecoderKind =
    if (playServices) QrDecoderKind.MlKit else QrDecoderKind.Zxing

/**
 * Opens the decoder of [qrDecoderKind]. If ML Kit cannot start, or stops during the scan, the
 * decoder continues with ZXing.
 */
internal fun openQrDecoder(
    playServices: Boolean,
    mlKit: () -> QrDecoder,
    zxing: () -> QrDecoder = ::ZxingQrDecoder,
): QrDecoder =
    when (qrDecoderKind(playServices)) {
        QrDecoderKind.Zxing -> zxing()
        QrDecoderKind.MlKit -> FallbackQrDecoder(mlKit, zxing)
    }

/** Opens the decoder for this device: ML Kit with Google Play Services, else ZXing. */
internal fun Context.openQrDecoder(): QrDecoder =
    openQrDecoder(hasPlayServices(), mlKit = { MlKitQrDecoder(applicationContext) })

/** True when the Google Play Services application is on the device, enabled, and current. */
internal fun Context.hasPlayServices(): Boolean =
    GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(this) ==
        ConnectionResult.SUCCESS

/**
 * Uses [primary] until it fails, then [fallback] for the rest of the scan. A failure to open
 * [primary] also selects [fallback].
 */
internal class FallbackQrDecoder(primary: () -> QrDecoder, private val fallback: () -> QrDecoder) :
    QrDecoder {
    private var current: QrDecoder

    /** The decoder that reads the next frame. */
    var kind: QrDecoderKind
        private set

    init {
        val opened =
            try {
                primary()
            } catch (_: RuntimeException) {
                null
            } catch (_: LinkageError) {
                null
            }
        current = opened ?: fallback()
        kind = if (opened != null) QrDecoderKind.MlKit else QrDecoderKind.Zxing
    }

    private var closed = false

    override fun decode(frame: LumaFrame): String? {
        if (closed) return null
        return try {
            current.decode(frame)
        } catch (failure: QrDecoderUnavailable) {
            if (kind == QrDecoderKind.Zxing) throw failure
            current.close()
            current = fallback()
            kind = QrDecoderKind.Zxing
            current.decode(frame)
        }
    }

    /** Closes the decoder. A frame that comes after [close] gives no text. */
    override fun close() {
        closed = true
        current.close()
    }
}

/** Reads QR codes with ZXing core. It holds no native code. */
internal class ZxingQrDecoder : QrDecoder {
    private val reader = QRCodeReader()

    @Suppress("SwallowedException")
    override fun decode(frame: LumaFrame): String? {
        val source =
            PlanarYUVLuminanceSource(
                frame.bytes,
                frame.rowStride,
                frame.height,
                0,
                0,
                frame.width,
                frame.height,
                false,
            )
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }
}

/**
 * Reads QR codes with ML Kit barcode scanning and its bundled model: the model is in the APK, and
 * the scan does not use the network. The decoder accepts only the QR format. It gives ML Kit an
 * NV21 image with the luminance of the frame and neutral chroma. NV21 has one chroma pair for each
 * 2 x 2 block, so the image drops the last column and row of a frame with an odd size.
 *
 * The decoder scans a blank image when it opens. Thus a failure to load the native library or the
 * model occurs in the constructor, and [openQrDecoder] selects ZXing.
 */
internal class MlKitQrDecoder(context: Context) : QrDecoder {
    private val scanner: BarcodeScanner

    private var image = ByteArray(0)

    init {
        startMlKit(context)
        scanner =
            BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
            )
        try {
            decode(
                LumaFrame(
                    ByteArray(WARM_UP_SIDE * WARM_UP_SIDE),
                    WARM_UP_SIDE,
                    WARM_UP_SIDE,
                    WARM_UP_SIDE,
                ),
            )
        } catch (failure: QrDecoderUnavailable) {
            scanner.close()
            throw IllegalStateException("ML Kit cannot scan.", failure)
        }
    }

    @Suppress("TooGenericExceptionCaught") // ML Kit gives no list of its run-time exceptions.
    override fun decode(frame: LumaFrame): String? {
        val width = frame.width and 1.inv()
        val height = frame.height and 1.inv()
        if (width == 0 || height == 0) return null
        val luma = width * height
        val size = luma + luma / 2
        if (image.size != size) {
            image = ByteArray(size)
            image.fill(NEUTRAL_CHROMA, luma, size)
        }
        for (row in 0 until height) {
            System.arraycopy(frame.bytes, row * frame.rowStride, image, row * width, width)
        }
        return try {
            val input =
                InputImage.fromByteArray(image, width, height, 0, InputImage.IMAGE_FORMAT_NV21)
            Tasks.await(scanner.process(input), SCAN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .firstNotNullOfOrNull { it.rawValue }
        } catch (failure: ExecutionException) {
            throw QrDecoderUnavailable(failure.cause ?: failure)
        } catch (failure: TimeoutException) {
            image = ByteArray(0)
            throw QrDecoderUnavailable(failure)
        } catch (failure: RuntimeException) {
            throw QrDecoderUnavailable(failure)
        } catch (_: InterruptedException) {
            image = ByteArray(0)
            Thread.currentThread().interrupt()
            null
        }
    }

    override fun close() = scanner.close()

    private companion object {
        const val NEUTRAL_CHROMA: Byte = 0x80.toByte()
        const val WARM_UP_SIDE = 32
        const val SCAN_TIMEOUT_SECONDS = 5L

        private var started = false

        /**
         * Starts ML Kit once in the process, with [NoPlayServicesBinding]. The debug manifest
         * removes the ML Kit start provider, so ML Kit starts only when the scanner opens, not at
         * each start of the application.
         */
        @Synchronized
        fun startMlKit(context: Context) {
            if (started) return
            MlKit.initialize(NoPlayServicesBinding(context.applicationContext))
            started = true
        }
    }
}

/**
 * The application context of ML Kit. After each scan, ML Kit sends a record of the call (API
 * `mlkit:vision`, a method key, the status, and the start and end times) to the telemetry service
 * of Google Play Services through a bound service. The bundled model needs no service of Google
 * Play Services, so this context refuses each binding to Google Play Services. The telemetry client
 * then fails and sends nothing (ADR-047).
 */
internal class NoPlayServicesBinding(base: Context) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = this

    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean =
        !service.isPlayServices() && super.bindService(service, conn, flags)

    override fun bindService(
        service: Intent,
        conn: ServiceConnection,
        flags: Context.BindServiceFlags,
    ): Boolean = !service.isPlayServices() && super.bindService(service, conn, flags)

    override fun bindService(
        service: Intent,
        flags: Int,
        executor: Executor,
        conn: ServiceConnection,
    ): Boolean = !service.isPlayServices() && super.bindService(service, flags, executor, conn)

    override fun bindService(
        service: Intent,
        flags: Context.BindServiceFlags,
        executor: Executor,
        conn: ServiceConnection,
    ): Boolean = !service.isPlayServices() && super.bindService(service, flags, executor, conn)

    private fun Intent.isPlayServices(): Boolean =
        (`package` ?: component?.packageName) == PLAY_SERVICES_PACKAGE

    private companion object {
        const val PLAY_SERVICES_PACKAGE = "com.google.android.gms"
    }
}
