// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraInfoUnavailableException
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import dev.po4yka.pact.feature.request.PairingScanner
import dev.po4yka.pact.feature.request.QrMatrix
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.awaitCancellation

/**
 * Makes the grid of a QR code for the text of one part, with ZXing core and the error correction
 * level M. The grid has no quiet zone: the pairing screen draws it (ADR-038, debug builds only).
 */
internal val trialQrMatrix: ((String) -> QrMatrix)? = { text -> qrMatrix(text) }

/**
 * The camera slot of the pairing scan step (ADR-038, debug builds only): a CameraX preview and a QR
 * decoder, ML Kit with Google Play Services and ZXing without them (ADR-047). It draws no overlay
 * and no blur over the camera.
 */
internal val trialScanner: PairingScanner? = { onText, onDenied, modifier ->
    CameraQrScanner(onText, onDenied, modifier)
}

internal fun qrMatrix(text: String): QrMatrix {
    val matrix = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
    val size = matrix.width
    return QrMatrix(size, BooleanArray(size * size) { matrix[it % size, it / size].toInt() == 1 })
}

private fun Context.cameraAllowed(): Boolean =
    checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Asks for the camera once and shows the preview when the camera is allowed. A refusal calls
 * [onDenied]: the pairing screen then shows the way to the settings.
 */
@Composable
private fun CameraQrScanner(
    onText: (String) -> Unit,
    onDenied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.cameraAllowed()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val denied by rememberUpdatedState(onDenied)
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) allowed = true else denied()
        }
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            launcher.launch(Manifest.permission.CAMERA)
        }
    }
    if (allowed) CameraPreview(onText, modifier) else Box(modifier)
}

@Composable
private fun CameraPreview(onText: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val text by rememberUpdatedState(onText)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    LaunchedEffect(owner) {
        val provider = ProcessCameraProvider.awaitInstance(context)
        val preview = Preview.Builder().build()
        preview.setSurfaceProvider { request = it }
        val analysis =
            ImageAnalysis.Builder()
                .setResolutionSelector(ANALYSIS_RESOLUTION)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        val worker = Executors.newSingleThreadExecutor()
        val main = context.mainExecutor
        val app = context.applicationContext
        val analyzer = QrAnalyzer(app::openQrDecoder) { found -> main.execute { text(found) } }
        analysis.setAnalyzer(worker, analyzer)
        try {
            provider.bindToLifecycle(owner, provider.selector(), preview, analysis)
            awaitCancellation()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: CameraInfoUnavailableException) {
            request = null
        } catch (_: IllegalArgumentException) {
            request = null
        } catch (_: IllegalStateException) {
            request = null
        } finally {
            provider.unbind(preview, analysis)
            analysis.clearAnalyzer()
            worker.execute(analyzer::close)
            worker.shutdown()
            request = null
        }
    }
    val current = request
    if (current != null) CameraXViewfinder(current, modifier) else Box(modifier)
}

/**
 * A part is a QR code of about version 20 (97 modules). At 640 x 480 a module is about 3 pixels, so
 * the analysis asks for 1280 x 720 or the closest size.
 */
private val ANALYSIS_RESOLUTION: ResolutionSelector =
    ResolutionSelector.Builder()
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
            ),
        )
        .build()

private const val ANALYSIS_WIDTH = 1280
private const val ANALYSIS_HEIGHT = 720

/** The back camera, or the front camera on a device without one. */
private fun ProcessCameraProvider.selector(): CameraSelector =
    if (hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
        CameraSelector.DEFAULT_BACK_CAMERA
    } else {
        CameraSelector.DEFAULT_FRONT_CAMERA
    }

/**
 * Reads the QR codes in the luminance plane of each frame with the decoder of [open]. A text that
 * is the same as the text of the frame before it is not given again.
 *
 * The analyzer opens the decoder at the first frame, on the thread of the analysis: ML Kit waits
 * for a scan when it opens, and it cannot wait on the main thread. Call [close] on the same thread.
 */
internal class QrAnalyzer(private val open: () -> QrDecoder, private val onText: (String) -> Unit) :
    ImageAnalysis.Analyzer {
    private var buffer = ByteArray(0)
    private var last: String? = null
    private var decoder: QrDecoder? = null
    private var closed = false

    override fun analyze(image: ImageProxy) {
        image.use {
            if (!closed) decode(it)?.takeIf { text -> text != last }?.let(::emit)
        }
    }

    /** Closes the decoder. The analyzer reads no frame after this. */
    fun close() {
        closed = true
        decoder?.close()
        decoder = null
    }

    private fun emit(text: String) {
        last = text
        onText(text)
    }

    @Suppress("SwallowedException")
    private fun decode(image: ImageProxy): String? {
        val plane = image.planes.first()
        val data = plane.buffer
        val stride = plane.rowStride
        val size = stride * image.height
        if (buffer.size != size) buffer = ByteArray(size)
        data.rewind()
        data.get(buffer, 0, minOf(data.remaining(), size))
        return try {
            val current = decoder ?: open().also { decoder = it }
            current.decode(LumaFrame(buffer, stride, image.width, image.height))
        } catch (_: QrDecoderUnavailable) {
            null
        }
    }
}
