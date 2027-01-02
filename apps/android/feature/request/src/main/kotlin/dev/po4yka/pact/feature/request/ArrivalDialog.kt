// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.sensitiveData

/** Finds the contact of a capsule. Returns false when the model did not take the capsule. */
internal fun InboxModel.openArrival(capsule: ByteArray, taken: () -> Unit = {}): Boolean =
    directory.open(capsule, taken)

/**
 * Shows the contact that a received capsule names before Pact opens it. The name comes from the
 * saved pairing. The text must not say that this contact sent the capsule: only the core can verify
 * that.
 */
@Composable
internal fun ArrivalDialog(arrival: Arrival, model: InboxModel) {
    val dismiss = { model.closeArrival(arrival, check = false) }
    val contact = arrival.contact
    PaneAlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(
                stringResource(
                    if (contact == null) R.string.arrival_unknown_title else R.string.arrival_title,
                ),
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (contact == null) {
                    Text(stringResource(R.string.arrival_unknown))
                } else {
                    contact.localAlias?.let { DialogTerm(stringResource(R.string.alias_name), it) }
                    DialogTerm(stringResource(R.string.device_reported), contact.name)
                    FingerprintBlock(stringResource(R.string.device_fingerprint), contact.deviceId)
                    Text(stringResource(R.string.arrival_body))
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            if (contact == null) {
                TextButton(dismiss) { Text(stringResource(R.string.arrival_close)) }
            } else {
                TextButton({ model.closeArrival(arrival, check = true) }) {
                    Text(stringResource(R.string.arrival_check))
                }
            }
        },
        dismissButton = {
            if (contact != null) {
                TextButton(dismiss) { Text(stringResource(R.string.confirm_cancel)) }
            }
        },
    )
}
