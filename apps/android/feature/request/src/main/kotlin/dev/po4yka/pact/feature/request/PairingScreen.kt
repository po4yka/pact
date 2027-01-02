// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.inside
import dev.po4yka.pact.core.ffi.PairingProgress
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers

/**
 * The screens of the pairing flow (docs/DESIGN.md §5.4) in a neutral scheme. [qrMatrix] makes the
 * grid of one QR part, and [scanner] is the camera of the scan step. [person] is the answer to the
 * question about the person. [qrContext] runs [qrMatrix] away from the main thread; a test can run
 * it in place.
 */
@Composable
fun PairingScreen(
    state: PairingState,
    actions: PairingActions,
    qrMatrix: (String) -> QrMatrix,
    scanner: PairingScanner,
    modifier: Modifier = Modifier,
    qrContext: CoroutineContext = Dispatchers.Default,
    deviceName: DeviceNameDraft? = null,
    person: PairingPerson = remember { PairingPerson() },
) {
    if (state.step.inProgress) KeepScreenOn()
    if (state.stopping) StopDialog(actions)
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { PairingTopBar(actions.close.takeUnless { state.step is PairingStep.Added }) },
    ) { padding ->
        val fold = PactTheme.contentFold
        val media: (@Composable (Modifier) -> Unit)? =
            when {
                state.step is PairingStep.Show && state.part != null -> { size ->
                    QrImage(rememberQrMatrix(state.part, qrMatrix, qrContext), size)
                }
                state.step is PairingStep.Scan && !state.cameraDenied -> { size ->
                    scanner(actions.scanned, actions.cameraDenied, size)
                }
                else -> null
            }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val local = fold.inside(padding, maxWidth, maxHeight)
            CodeLayout(local, media) { code ->
                when (val step = state.step) {
                    PairingStep.Start -> StartStep(state.notice, person, deviceName, actions)
                    is PairingStep.Show -> ShowStep(step.progress, state, actions, code)
                    is PairingStep.Scan -> ScanStep(state, actions, code)
                    is PairingStep.Review ->
                        ReviewStep(step.progress, state.notice, actions.confirm)
                    is PairingStep.Added -> AddedStep(step.progress, actions)
                    PairingStep.Stopped -> StoppedStep(actions)
                }
            }
        }
    }
}

/**
 * The top app bar with the close action: the same action as the back gesture. The step "Contact
 * added" has no close action, because its button ends the pairing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairingTopBar(close: (() -> Unit)?) {
    TopAppBar(
        title = {},
        navigationIcon = {
            if (close != null) {
                IconButton(onClick = close) {
                    Icon(
                        painterResource(R.drawable.request_close),
                        contentDescription = stringResource(R.string.pairing_close),
                    )
                }
            }
        },
    )
}

@Composable
internal fun StepTitle(text: String) {
    Text(
        text,
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
    )
}

@Composable
internal fun StepText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun ColumnScope.StartStep(
    notice: PairingNotice?,
    person: PairingPerson,
    deviceName: DeviceNameDraft?,
    actions: PairingActions,
) {
    val ready = person.choice != null
    StepTitle(stringResource(R.string.pairing_start_title))
    StepText(stringResource(R.string.pairing_start_text))
    StepText(stringResource(R.string.pairing_start_video))
    PairingNoticeText(notice)
    if (person.contacts.isNotEmpty()) PairingPersonField(person)
    deviceName?.let { DeviceNameField(it) }
    Button(actions.start, Modifier.fillMaxWidth(), enabled = ready) {
        Text(stringResource(R.string.pairing_start_show))
    }
    OutlinedButton(actions.join, Modifier.fillMaxWidth(), enabled = ready) {
        Text(stringResource(R.string.pairing_start_scan))
    }
}

@Composable
private fun ColumnScope.AddedStep(progress: PairingProgress, actions: PairingActions) {
    StepTitle(stringResource(R.string.pairing_added_title))
    PairingPeerName(progress)
    Button(actions.done, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.signed_done))
    }
}

@Composable
private fun ColumnScope.StoppedStep(actions: PairingActions) {
    StepTitle(stringResource(R.string.pairing_stopped_title))
    StepText(stringResource(R.string.pairing_paused))
    Button(actions.startAgain, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pairing_stop_keep))
    }
}
