// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.po4yka.pact.core.designsystem.ScanParts
import dev.po4yka.pact.core.designsystem.ScanProgress
import dev.po4yka.pact.core.designsystem.SplitDisc
import dev.po4yka.pact.core.ffi.PAIRING_CODES
import dev.po4yka.pact.core.ffi.PairingProgress
import dev.po4yka.pact.core.ffi.PairingStage
import kotlin.coroutines.CoroutineContext
import kotlin.math.floor
import kotlinx.coroutines.withContext

private val DISC_SIDE = 48.dp

/** The width of the quiet zone around a QR code, in modules. */
private const val QUIET_ZONE_MODULES = 4

/** The maximum side of the pairing code. */
internal val QR_SIDE = 304.dp

/**
 * The square grid of the modules of a QR code, without the quiet zone: [size] modules on each side.
 * [get] is true for a dark module. The factory of the app makes it from the text of a part.
 */
@Immutable
class QrMatrix(val size: Int, modules: BooleanArray) {
    private val modules: BooleanArray = modules.copyOf()

    init {
        require(size > 0 && modules.size == size * size) { "The grid must be square." }
    }

    /** True when the module in column [x] and row [y] is dark. */
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]
}

/**
 * The scanner slot of the scan step: it shows the camera and calls [onText] for each QR text that
 * it reads. It calls [onDenied] when the user does not allow the camera. It draws no overlay of its
 * own, and the pairing screen draws none over it.
 */
typealias PairingScanner =
    @Composable (onText: (String) -> Unit, onDenied: () -> Unit, modifier: Modifier) -> Unit

/**
 * The grid of [part], made by [factory] in [context], so the encoding of a part does not block the
 * main thread at each frame. Until the grid of a new part is ready, the image keeps the grid of the
 * part before it, so the image does not flash. Null only before the first grid.
 */
@Composable
internal fun rememberQrMatrix(
    part: String,
    factory: (String) -> QrMatrix,
    context: CoroutineContext,
): QrMatrix? {
    val make by rememberUpdatedState(factory)
    val matrix by
        produceState<QrMatrix?>(null, part, context) { value = withContext(context) { make(part) } }
    return matrix
}

/**
 * The QR image: dark modules on a light ground, also in the dark theme, with a quiet zone of
 * [QUIET_ZONE_MODULES] modules. The image has no semantics: a screen reader cannot use it. A null
 * [matrix] draws the light ground only, at the same size.
 */
@Composable
internal fun QrImage(matrix: QrMatrix?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.size(QR_SIDE), contentAlignment = Alignment.Center) {
        if (
            matrix != null &&
                minOf(constraints.maxWidth, constraints.maxHeight) <
                    matrix.size + 2 * QUIET_ZONE_MODULES
        ) {
            Text(
                stringResource(R.string.qr_enlarge),
                Modifier.verticalScroll(rememberScrollState()),
            )
            return@BoxWithConstraints
        }
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            drawRect(Color.White)
            if (matrix == null) return@Canvas
            val modules = matrix.size + 2 * QUIET_ZONE_MODULES
            val cell = floor(size.minDimension / modules)
            val origin =
                Offset(
                    floor((size.width - cell * modules) / 2f) + cell * QUIET_ZONE_MODULES,
                    floor((size.height - cell * modules) / 2f) + cell * QUIET_ZONE_MODULES,
                )
            for (y in 0 until matrix.size) {
                drawQrRow(matrix, y, origin, cell)
            }
        }
    }
}

private fun DrawScope.drawQrRow(matrix: QrMatrix, y: Int, origin: Offset, cell: Float) {
    var x = 0
    while (x < matrix.size) {
        if (!matrix[x, y]) {
            x++
            continue
        }
        val start = x
        while (x < matrix.size && matrix[x, y]) x++
        drawRect(
            Color.Black,
            Offset(origin.x + start * cell, origin.y + y * cell),
            Size((x - start) * cell, cell),
        )
    }
}

@Composable
internal fun ColumnScope.ShowStep(
    progress: PairingProgress,
    state: PairingState,
    actions: PairingActions,
    content: @Composable () -> Unit,
) {
    StepTitle(stringResource(R.string.pairing_show_title))
    PairingNoticeText(state.notice)
    StepText(stringResource(R.string.pairing_show_text))
    val last = progress.stage == PairingStage.Complete
    if (last) StepText(stringResource(R.string.pairing_last_text))
    content()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SplitDisc(0, Modifier.size(DISC_SIDE))
        Text(
            stringResource(
                R.string.pairing_show_count,
                (progress.shownCode ?: 1).toString(),
                PAIRING_CODES.toString(),
            ),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    if (last) {
        Button(actions.done, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pairing_show_done))
        }
    } else {
        Button(actions.scan, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pairing_show_scan))
        }
    }
}

@Composable
internal fun ColumnScope.ScanStep(
    state: PairingState,
    actions: PairingActions,
    content: @Composable () -> Unit,
) {
    StepTitle(stringResource(R.string.pairing_scan_title))
    StepText(stringResource(R.string.pairing_scan_text))
    if (state.cameraDenied) {
        CameraRecheck(actions.cameraAllowed)
        StepText(stringResource(R.string.pairing_camera_denied))
        actions.openSettings?.let { open ->
            Button(open, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.pairing_camera_settings))
            }
        }
        ShowCodeButton(actions.showCode)
        return
    }
    content()
    StepText(stringResource(R.string.pairing_scan_keep))
    val progress = state.progress
    ScanProgress(
        ScanParts(
            accepted = (0 until (progress?.read ?: 0)).toSet(),
            total = progress?.total,
        ),
        Modifier.fillMaxWidth(),
    )
    ShowCodeButton(actions.showCode)
}

/** Goes back to the code of this phone, so the other phone can scan it first. */
@Composable
private fun ShowCodeButton(onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pairing_scan_show))
    }
}

/**
 * Checks the camera permission each time the screen resumes after a denial, for example after the
 * return from the settings. When the user allowed the camera, [onAllowed] shows the scanner again.
 */
@Composable
private fun CameraRecheck(onAllowed: () -> Unit) {
    val context = LocalContext.current
    val allowed by rememberUpdatedState(onAllowed)
    LifecycleResumeEffect(context) {
        if (
            context.checkSelfPermission(Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        ) {
            allowed()
        }
        onPauseOrDispose {}
    }
}
