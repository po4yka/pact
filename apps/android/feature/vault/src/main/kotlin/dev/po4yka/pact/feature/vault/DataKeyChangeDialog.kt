// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.ProtectDialogWindow

@Composable
internal fun ConfirmDataKeyChange(onConfirm: () -> Unit, onCancel: () -> Unit) {
    PaneAlertDialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.vault_rotate_title)) },
        text = {
            Text(
                stringResource(R.string.vault_rotate_warning),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            ProtectDialogWindow()
            Button(onClick = onConfirm) { Text(stringResource(R.string.vault_rotate_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
