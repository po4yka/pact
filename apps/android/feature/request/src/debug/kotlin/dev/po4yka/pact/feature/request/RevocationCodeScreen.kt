// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.ffi.EmergencyExport
import dev.po4yka.pact.core.ffi.encodeFile
import dev.po4yka.pact.core.ffi.readEmergencyCopy
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The ways to save and to send the signed revocation code of this phone. The user has no other
 * record to compare the fingerprint with, so the screen asks for no comparison.
 */
@Composable
internal fun RevocationCodeScreen(
    model: InboxModel,
    radio: RadioUi,
    text: String,
    modifier: Modifier = Modifier,
    identify: suspend (ByteArray) -> String = { event -> model.ownFingerprint(event) },
) {
    val event = remember(text) { checkNotNull(RevocationText.decode(text)) }
    RequestScaffold(stringResource(R.string.code_title), model::back, modifier) { padding ->
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            RevocationNote(
                R.string.code_warning,
                R.string.code_warning_body,
                DesignR.drawable.symbol_warning,
            )
            FileDelivery(model, { encodeFile(event, true) }) { file ->
                SaveCode(text, file) { PrintEmergency(model, radio, event) }
                SendCode(event, radio, file)
            }
            OwnFingerprint(event, identify)
            OutlinedCard(Modifier.fillMaxWidth()) { PhoneLossRow() }
        }
    }
}

@Composable
private fun SaveCode(text: String, file: DeliveryActions, print: @Composable () -> Unit) {
    val context = LocalContext.current
    ToolGroup(R.string.code_save) {
        print()
        CodeRow(
            R.string.transfer_save,
            DesignR.drawable.symbol_description,
            R.string.code_file_note,
            file.save,
        )
        CodeRow(R.string.code_share, R.drawable.symbol_share, R.string.code_share_note) {
            shareText(context, text)
        }
    }
}

@Composable
private fun SendCode(event: ByteArray, radio: RadioUi, file: DeliveryActions) {
    ToolGroup(R.string.code_send) {
        CodeRow(R.string.transfer_share, R.drawable.symbol_share, onClick = file.share)
        RadioActions(
            radio,
            { encodeFile(event, true) },
            file.explain,
            row = { label, start ->
                val scans = label == R.string.radio_scan_send
                val icon = if (scans) R.drawable.symbol_android else R.drawable.symbol_bluetooth
                CodeRow(label, icon, onClick = start)
            },
        ) {}
    }
}

/** An action for the code. It opens no screen, so it has no arrow. */
@Composable
internal fun CodeRow(label: Int, icon: Int, note: Int? = null, onClick: () -> Unit) {
    DirectoryRow(
        label,
        icon,
        supporting = note?.let { stringResource(it) },
        disclosure = false,
        onClick = onClick,
    )
}

@Composable
private fun OwnFingerprint(event: ByteArray, identify: suspend (ByteArray) -> String) {
    var fingerprint by remember(event) { mutableStateOf<String?>(null) }
    var failed by remember(event) { mutableStateOf(false) }
    LaunchedEffect(event) { attemptTransfer({ failed = true }) { fingerprint = identify(event) } }
    val phone = stringResource(R.string.code_phone)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ToolGroup(R.string.code_phone) {
            Column(Modifier.padding(16.dp)) {
                when (val value = fingerprint) {
                    null -> if (failed) FingerprintError() else CircularProgressIndicator()
                    else ->
                        FingerprintBlock(
                            stringResource(R.string.device_fingerprint),
                            value,
                            large = false,
                            copyOwner = phone,
                        ) {
                            Text(phone, style = MaterialTheme.typography.bodyLarge)
                        }
                }
            }
        }
        if (fingerprint != null) {
            Text(
                stringResource(
                    R.string.code_scan_steps,
                    stringResource(R.string.book_title),
                    stringResource(R.string.device_manage),
                    stringResource(R.string.paper_scan),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun FingerprintError() {
    Text(
        stringResource(R.string.code_unread),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
    )
}

private suspend fun InboxModel.ownFingerprint(
    event: ByteArray,
    context: CoroutineContext = Dispatchers.Default,
): String {
    val copy = (persistent as EmergencyExport).emergencyCopy(event)
    return withContext(context) { readEmergencyCopy(copy).deviceId }
}
