// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource

@Composable
internal fun StopDialog(actions: PairingActions) {
    AlertDialog(
        onDismissRequest = actions.keepPairing,
        title = { Text(stringResource(R.string.pairing_stop_title)) },
        text = { Text(stringResource(R.string.pairing_stop_text)) },
        confirmButton = {
            ProtectWindow()
            TextButton({ actions.close?.invoke() }) {
                Text(stringResource(R.string.pairing_stop_confirm))
            }
        },
        dismissButton = {
            TextButton(actions.keepPairing) { Text(stringResource(R.string.pairing_stop_keep)) }
        },
    )
}
