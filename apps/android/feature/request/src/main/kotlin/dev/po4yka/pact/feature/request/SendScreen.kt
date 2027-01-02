// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.ffi.SavedContact

/** Shares the capsule [text] after a short note that tells the reader how to open it. */
internal fun shareCapsule(context: Context, text: String) {
    shareText(context, CapsuleText.message(context.getString(R.string.send_message_note), text))
}

/** Opens the system share sheet with [text] as plain text. Pact does not record the chosen app. */
fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

/**
 * The send screen of a capsule (docs/DESIGN.md §5.5): the short line about the carrier, the line
 * about the message format, and the share action. When [firstSend] returns true, Pact first shows
 * the full explanation, and the share starts only after "Continue". [send] starts the share.
 * [explanationShown] is the first state of the explanation: a screenshot test opens it without a
 * tap.
 */
@Composable
fun SendScreen(
    kind: SendKind,
    firstSend: () -> Boolean,
    send: () -> Unit,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    explanationShown: Boolean = false,
    contact: SavedContact? = null,
    deadline: SentDeadline? = null,
    content: (@Composable () -> Unit)? = null,
) {
    var explaining by remember { mutableStateOf(explanationShown) }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { SendTopBar(kind, close) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (contact != null) {
                Text(
                    stringResource(R.string.send_recipient),
                    style = MaterialTheme.typography.titleMedium,
                )
                contact.localAlias?.let { DialogTerm(stringResource(R.string.alias_name), it) }
                DialogTerm(stringResource(R.string.device_reported), contact.name)
                FingerprintBlock(stringResource(R.string.device_fingerprint), contact.deviceId)
            }
            deadline?.let { Text(deadlineText(it.freshness, it.at, rememberMinuteNow(it.at))) }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    stringResource(R.string.send_handoff),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(stringResource(R.string.send_short_line))
                Text(
                    stringResource(R.string.send_candidate_line),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Button(
                onClick = { if (firstSend()) explaining = true else send() },
                Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.send_action))
            }
            content?.invoke()
        }
        if (explaining) {
            CarrierExplanation(
                onContinue = {
                    explaining = false
                    send()
                },
                onCancel = { explaining = false },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SendTopBar(kind: SendKind, close: () -> Unit) {
    val title =
        when (kind) {
            SendKind.Request -> R.string.send_title_request
            SendKind.Answer -> R.string.send_title_answer
        }
    TopAppBar(
        title = { Text(stringResource(title)) },
        navigationIcon = {
            IconButton(onClick = close) {
                Icon(
                    painterResource(R.drawable.request_close),
                    contentDescription = stringResource(R.string.review_close),
                )
            }
        },
    )
}

@Composable
internal fun CarrierExplanation(onContinue: () -> Unit, onCancel: () -> Unit) {
    PaneAlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.send_explain_title)) },
        text = {
            Text(
                stringResource(R.string.send_explain_text),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            ProtectWindow()
            TextButton(onClick = onContinue) {
                Text(stringResource(R.string.send_explain_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.confirm_cancel)) }
        },
    )
}
