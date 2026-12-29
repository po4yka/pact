// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR

/** A full code from the contact can help. */
internal val InboxMessage.asksForCode: Boolean
    get() = this == InboxMessage.NotRevocation || this == InboxMessage.RevocationUnverified

/**
 * Checks the revocation of a lost phone of a contact. A paste and a file open the same
 * confirmation. A scan only makes a file, so it cannot block a device. The Requests destination
 * shows the inbox instead, because only the inbox shows a file from another app.
 */
@Composable
internal fun RevocationCheckScreen(
    model: InboxModel,
    directory: Boolean,
    tools: TransferSlots?,
    modifier: Modifier = Modifier,
) {
    if (!directory) {
        LaunchedEffect(model) { model.back() }
        return
    }
    val state by model.state.collectAsState()
    val current by model.book.collectAsState()
    val book = current ?: return
    val target by model.revocation.collectAsState()
    target?.let { RevocationDialog(it, model) }
    val context = LocalContext.current
    RequestScaffold(stringResource(R.string.book_import), model::back, modifier) { padding ->
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            CheckNote()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    DirectoryRow(
                        R.string.check_paste,
                        DesignR.drawable.symbol_content_copy,
                        disclosure = false,
                    ) {
                        model.withSelection(book, RequestRoute.Check) {
                            val text = readClipboardText(context)
                            model.previewRevocation(RevocationText.decode(text?.trim()))
                        }
                    }
                    state.message?.let { CheckError(it, state.action) }
                    tools?.tools?.invoke(book, TransferPlace.RevocationFile)
                }
                Text(
                    stringResource(R.string.check_note),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            tools?.tools?.invoke(book, TransferPlace.RevocationCopy)
        }
    }
}

@Composable
private fun CheckNote() {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(painterResource(DesignR.drawable.symbol_smartphone), contentDescription = null)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.check_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.check_body), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CheckError(message: InboxMessage, action: Int) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(message, action) { view.bringIntoView() }
    Row(
        Modifier.bringIntoViewRequester(view)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painterResource(DesignR.drawable.symbol_warning),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
        )
        Column {
            Text(
                messageText(message, contactLabel = "", durable = true),
                color = MaterialTheme.colorScheme.error,
            )
            if (message.asksForCode) Text(stringResource(R.string.check_ask))
        }
    }
}
