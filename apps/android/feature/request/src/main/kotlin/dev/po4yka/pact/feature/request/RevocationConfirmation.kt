// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.StatusView
import dev.po4yka.pact.core.designsystem.TrustStatePresentation
import dev.po4yka.pact.core.designsystem.content
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.RevocationPreview

/** The device of a signed revocation, and what the block does. */
@Composable
internal fun RevocationDialog(target: RevocationPreview, model: InboxModel) {
    val dismiss = { model.dismissRevocation(target) }
    PaneAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.revoke_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                RevocationDevice(target)
                RevocationNote(R.string.revoke_signature, R.string.revoke_signature_body)
                RevocationNote(R.string.revoke_effect, R.string.revoke_effect_body)
            }
        },
        confirmButton = {
            ProtectWindow()
            TextButton({ model.applyRevocation(target) }) {
                Text(stringResource(R.string.book_revoke))
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}

/**
 * The blocked device, after the core saved the change. The Requests destination shows the inbox
 * instead, because only the inbox shows a file from another app.
 */
@Composable
internal fun RevocationResultScreen(
    device: RevocationPreview,
    directory: Boolean,
    close: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!directory) {
        LaunchedEffect(device) { close() }
        return
    }
    val blocked = stringResource(R.string.revoked_title)
    RequestScaffold(stringResource(R.string.book_import), close, modifier) { padding ->
        Column(
            Modifier.fillMaxSize()
                .semantics { paneTitle = blocked }
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RevocationDevice(device)
                    }
                }
                StatusView(TrustStatePresentation.Revoked.content(), Modifier.fillMaxWidth())
            }
            RevocationNote(R.string.revoked_title, R.string.revoked_body, R.drawable.request_info)
            Button(close, Modifier.fillMaxWidth()) { Text(stringResource(R.string.signed_done)) }
        }
    }
}

/** The name and the fingerprint that the user compares before the block. */
@Composable
private fun RevocationDevice(device: RevocationPreview) {
    DeviceName(device.name)
    FingerprintBlock(
        stringResource(R.string.device_fingerprint),
        device.deviceId,
        copyOwner = "${isolated(device.name)} · ${device.deviceId}",
    )
}

/** A fact about a revocation: a title and the text below it. */
@Composable
internal fun RevocationNote(title: Int, body: Int, icon: Int? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        icon?.let { Icon(painterResource(it), contentDescription = null) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
