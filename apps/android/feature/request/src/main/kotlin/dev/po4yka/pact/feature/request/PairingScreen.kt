// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.SplitDisc
import dev.po4yka.pact.core.ffi.PairingCode
import kotlin.coroutines.CoroutineContext
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.Dispatchers

private val MIN_TOUCH_TARGET = 48.dp
private val DISC_SIDE = 48.dp
private val COMPARE_DISC_SIDE = 96.dp

/**
 * The actions of the pairing screens. [openSettings] is null when the app cannot open them. [close]
 * is the action of the close button, the same action as the back gesture. When it is null, the
 * screen has no close button.
 */
@Immutable
data class PairingActions(
    val start: () -> Unit,
    val scan: () -> Unit,
    val scanned: (String) -> Unit,
    val showCode: () -> Unit,
    val cameraDenied: () -> Unit,
    val cameraAllowed: () -> Unit,
    val otherScanned: () -> Unit,
    val codesMatch: () -> Unit,
    val codesDiffer: () -> Unit,
    val add: () -> Unit,
    val cancelConfirm: () -> Unit,
    val done: () -> Unit,
    val startAgain: () -> Unit,
    val openSettings: (() -> Unit)? = null,
    val close: (() -> Unit)? = null,
) {
    companion object {
        /** The actions of [model]. */
        fun of(model: PairingModel, openSettings: (() -> Unit)? = null): PairingActions =
            PairingActions(
                start = model::start,
                scan = model::scan,
                scanned = model::onScanned,
                showCode = model::showCode,
                cameraDenied = model::cameraDenied,
                cameraAllowed = model::cameraAllowed,
                otherScanned = model::otherScanned,
                codesMatch = model::codesMatch,
                codesDiffer = model::codesDiffer,
                add = model::add,
                cancelConfirm = model::cancelConfirm,
                done = model::done,
                startAgain = model::startAgain,
                openSettings = openSettings,
                close = model::back,
            )
    }
}

/**
 * The screens of the pairing flow (docs/DESIGN.md §5.4) in a neutral scheme. [qrMatrix] makes the
 * grid of one QR part, and [scanner] is the camera of the scan step. [contactLabel] names the
 * device in the decision to add it. [initialMarks] are the rows that a screenshot test marks at the
 * start. [qrContext] runs [qrMatrix] away from the main thread; a test can run it in place.
 */
@Composable
fun PairingScreen(
    state: PairingState,
    contactLabel: String,
    actions: PairingActions,
    qrMatrix: (String) -> QrMatrix,
    scanner: PairingScanner,
    modifier: Modifier = Modifier,
    initialMarks: ImmutableSet<Int> = persistentSetOf(),
    qrContext: CoroutineContext = Dispatchers.Default,
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { PairingTopBar(state.step, actions.close) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val step = state.step) {
                PairingStep.Start -> StartStep(actions)
                is PairingStep.Show -> ShowStep(step, state.part, qrMatrix, qrContext, actions)
                is PairingStep.Scan -> ScanStep(state, scanner, actions)
                is PairingStep.Compare,
                is PairingStep.Confirm -> {
                    CompareStep(step.comparedCode(), initialMarks, actions)
                    if (step is PairingStep.Confirm) ConfirmDialog(contactLabel, actions)
                }
                PairingStep.Waiting -> WaitingStep(actions)
                is PairingStep.Stopped -> StoppedStep(step.reason, actions)
            }
        }
    }
}

/**
 * The top app bar with the close action: the same action as the back gesture. The wait has no close
 * action, because the contact is saved and "Done" ends the step.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairingTopBar(step: PairingStep, close: (() -> Unit)?) {
    TopAppBar(
        title = {},
        navigationIcon = {
            if (close != null && step != PairingStep.Waiting) {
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

private fun PairingStep.comparedCode(): PairingCode =
    when (this) {
        is PairingStep.Compare -> code
        is PairingStep.Confirm -> code
        else -> error("The step has no comparison.")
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
private fun ColumnScope.StartStep(actions: PairingActions) {
    StepTitle(stringResource(R.string.pairing_start_title))
    StepText(stringResource(R.string.pairing_start_text))
    Button(actions.start, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pairing_start_first))
    }
}

@Composable
private fun ColumnScope.ShowStep(
    step: PairingStep.Show,
    part: String?,
    qrMatrix: (String) -> QrMatrix,
    qrContext: CoroutineContext,
    actions: PairingActions,
) {
    StepTitle(stringResource(R.string.pairing_show_title))
    StepText(stringResource(R.string.pairing_show_text))
    if (part != null) {
        QrImage(
            rememberQrMatrix(part, qrMatrix, qrContext),
            Modifier.align(Alignment.CenterHorizontally),
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SplitDisc(0, Modifier.size(DISC_SIDE))
        Text(
            stringResource(R.string.pairing_compare_title, step.exchange, EXCHANGES),
            style = MaterialTheme.typography.titleMedium,
        )
    }
    if (step.scanned) {
        Button(actions.otherScanned, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pairing_show_done))
        }
    } else {
        Button(actions.scan, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pairing_show_scan))
        }
    }
}

@Composable
private fun ColumnScope.CompareStep(
    code: PairingCode,
    initialMarks: ImmutableSet<Int>,
    actions: PairingActions,
) {
    var marks by rememberSaveable(code.position) { mutableStateOf<Set<Int>>(HashSet(initialMarks)) }
    StepTitle(stringResource(R.string.pairing_compare_title, code.position, code.total))
    StepText(stringResource(R.string.pairing_compare_text))
    SplitDisc(code.position, Modifier.size(COMPARE_DISC_SIDE).align(Alignment.CenterHorizontally))
    Column {
        code.groups.forEachIndexed { index, group ->
            CompareRow(index + 1, group, index in marks) { marked ->
                marks = HashSet(marks).apply { if (marked) add(index) else remove(index) }
            }
        }
    }
    Button(actions.codesMatch, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pairing_compare_match))
    }
    OutlinedButton(actions.codesDiffer, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pairing_compare_mismatch))
    }
}

/**
 * One numbered row of a comparison. The user may mark the row. The mark is only a memory aid, and
 * it changes nothing in the verification.
 */
@Composable
private fun CompareRow(number: Int, group: String, marked: Boolean, onMark: (Boolean) -> Unit) {
    val background = if (marked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val spoken = group.toList().joinToString(" ")
    Row(
        Modifier.fillMaxWidth()
            .toggleable(marked, role = Role.Checkbox, onValueChange = onMark)
            .background(background)
            .heightIn(min = MIN_TOUCH_TARGET)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.pairing_row, number),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            group,
            Modifier.semantics { contentDescription = spoken },
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.titleMedium,
        )
        Checkbox(marked, onCheckedChange = null)
    }
}

@Composable
private fun ConfirmDialog(contactLabel: String, actions: PairingActions) {
    AlertDialog(
        onDismissRequest = actions.cancelConfirm,
        title = { Text(stringResource(R.string.pairing_confirm_title)) },
        text = { Text(stringResource(R.string.pairing_confirm_text, contactLabel)) },
        confirmButton = {
            TextButton(actions.add) { Text(stringResource(R.string.pairing_confirm_add)) }
        },
        dismissButton = {
            TextButton(actions.cancelConfirm) { Text(stringResource(R.string.confirm_cancel)) }
        },
    )
}

@Composable
private fun ColumnScope.WaitingStep(actions: PairingActions) {
    StepTitle(stringResource(R.string.pairing_waiting_title))
    StepText(stringResource(R.string.pairing_waiting_text))
    Button(actions.done, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.signed_done))
    }
}

@Composable
private fun ColumnScope.StoppedStep(reason: StopReason, actions: PairingActions) {
    val text =
        when (reason) {
            StopReason.Mismatch -> R.string.pairing_stopped_mismatch
            StopReason.Code -> R.string.pairing_stopped_code
            StopReason.Failure -> R.string.pairing_stopped_failure
        }
    StepTitle(stringResource(R.string.pairing_stopped_title))
    StepText(stringResource(text))
    Button(actions.startAgain, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.pairing_stopped_again))
    }
}
