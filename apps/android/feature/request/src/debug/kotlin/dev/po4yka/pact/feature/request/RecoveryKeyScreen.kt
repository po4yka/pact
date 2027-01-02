// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.SecretRows

/**
 * Shows the [key] of a saved archive until the user confirms that they stored it, also after the
 * user used another application. The Back gesture asks for the same confirmation. Only a lock of
 * the session removes the key without it, and then the inbox tells the user.
 */
@Composable
internal fun RecoveryKeyScreen(key: String, stored: () -> Unit, modifier: Modifier = Modifier) {
    var confirm by remember { mutableStateOf(false) }
    KeepScreenOn()
    BackHandler { confirm = true }
    RequestScaffold(stringResource(R.string.archive_key), null, modifier) { padding ->
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            RevocationNote(R.string.key_saved, R.string.key_apart, DesignR.drawable.symbol_check)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecretRows(key)
                KeyNote(R.string.key_rows_note)
            }
            RevocationNote(
                R.string.key_once,
                R.string.key_once_body,
                DesignR.drawable.symbol_warning,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ confirm = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.archive_recorded))
                }
                KeyNote(R.string.key_limits)
            }
        }
    }
    if (confirm) ConfirmStoredKey(stored) { confirm = false }
}

@Composable
private fun KeyNote(text: Int) {
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 16.dp),
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun ConfirmStoredKey(stored: () -> Unit, cancel: () -> Unit) {
    PaneAlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.key_confirm)) },
        text = {
            Text(
                stringResource(R.string.key_confirm_body),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(R.string.archive_recorded, stored)
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, cancel) },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    )
}
