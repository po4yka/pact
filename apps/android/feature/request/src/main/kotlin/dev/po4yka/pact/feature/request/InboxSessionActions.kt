// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.PaneAlertDialog

internal fun LazyListScope.endSessionAction(
    endSession: (() -> Unit)?,
    visible: Boolean,
    durable: Boolean,
) {
    if (endSession != null && visible) {
        item { EndSessionAction(endSession, durable) }
    }
}

@Composable
internal fun EndSessionAction(endSession: () -> Unit, durable: Boolean) {
    var confirming by remember { mutableStateOf(false) }
    if (durable) {
        IconButton({ confirming = true }) {
            Icon(painterResource(R.drawable.request_lock), stringResource(R.string.book_lock))
        }
    } else {
        TextButton({ confirming = true }, Modifier.padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.inbox_end_session))
        }
    }
    if (confirming) {
        EndSessionDialog(
            durable = durable,
            confirm = {
                confirming = false
                endSession()
            },
            cancel = { confirming = false },
        )
    }
}

/** The confirmation of the "End session" action: [confirm] ends the session, [cancel] keeps it. */
@Composable
internal fun EndSessionDialog(confirm: () -> Unit, cancel: () -> Unit, durable: Boolean = false) {
    PaneAlertDialog(
        onDismissRequest = cancel,
        title = {
            Text(
                stringResource(
                    if (durable) R.string.book_lock_title else R.string.inbox_end_session_title,
                ),
            )
        },
        text = {
            Text(
                stringResource(
                    if (durable) R.string.book_close_session else R.string.inbox_end_session_text,
                ),
                Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            ProtectWindow()
            TextButton(confirm) {
                Text(
                    stringResource(if (durable) R.string.book_lock else R.string.inbox_end_session),
                )
            }
        },
        dismissButton = { TextButton(cancel) { Text(stringResource(R.string.confirm_cancel)) } },
    )
}
