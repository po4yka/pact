// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.sensitiveData
import kotlinx.coroutines.delay

/** The activity window cannot protect the separate window of a Compose dialog. */
internal fun Window.protectExchange() {
    addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    setHideOverlayWindows(true)
    decorView.filterTouchesWhenObscured = true
    decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
}

private fun Modifier.decisionInput(): Modifier =
    sensitiveData().onPreviewKeyEvent { it.key == Key.Enter || it.key == Key.NumPadEnter }

@Composable
internal fun DeclineDecision(label: Int, deadline: Long?, decline: () -> Unit) {
    if (deadline == null) return
    OutlinedButton(
        onClick = { if (beforeDeadline(deadline)) decline() },
        modifier = Modifier.fillMaxWidth().decisionInput(),
        enabled = remainingMinutes(deadline) >= 0,
    ) {
        Text(stringResource(label), Modifier.sensitiveData())
    }
}

@Composable
internal fun ConfirmDecision(
    label: Int,
    terms: String,
    deadline: Long? = null,
    approve: () -> Unit,
) {
    var confirming by remember(label, terms, deadline) { mutableStateOf(false) }
    val valid = deadline == null || remainingMinutes(deadline) >= 0
    Button(
        onClick = { confirming = true },
        modifier = Modifier.fillMaxWidth().decisionInput(),
        enabled = valid,
    ) {
        Text(stringResource(label), Modifier.sensitiveData())
    }
    if (confirming) {
        DecisionDialog(label, terms, deadline, valid, { confirming = false }, approve)
    }
}

@Composable
internal fun DecisionDialog(
    label: Int,
    terms: String,
    deadline: Long?,
    valid: Boolean,
    dismiss: () -> Unit,
    approve: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(label), Modifier.sensitiveData()) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(terms, Modifier.sensitiveData())
                Deadline(deadline)
            }
        },
        confirmButton = {
            SignButton(label, valid, deadline) {
                dismiss()
                approve()
            }
        },
        dismissButton = {
            TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

@Composable
private fun SignButton(label: Int, valid: Boolean, deadline: Long?, approve: () -> Unit) {
    val view = LocalView.current
    val window = (view.parent as DialogWindowProvider).window
    SideEffect { window.protectExchange() }
    val focused = LocalWindowInfo.current.isWindowFocused
    var ready by remember(window, focused) { mutableStateOf(false) }
    LaunchedEffect(window, focused) {
        if (focused) {
            delay(1000L)
            ready = true
        }
    }
    Button(
        onClick = {
            if (ready && view.hasWindowFocus() && (deadline == null || beforeDeadline(deadline))) {
                approve()
            }
        },
        modifier = Modifier.decisionInput(),
        enabled = ready && valid,
    ) {
        Text(stringResource(label), Modifier.sensitiveData())
    }
}
