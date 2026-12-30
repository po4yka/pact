// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData

/**
 * The contacts and requests before the unlock, the same in the two destinations. The failure of an
 * unlock or the reason of a lock replaces the sentence and keeps the title.
 */
@Composable
internal fun LockedDirectory(
    state: InboxState,
    unlock: () -> Unit,
    directory: Boolean,
    modifier: Modifier = Modifier,
) {
    CenteredArea(directory, modifier) {
        StatePrompt(
            R.drawable.request_locked,
            stringResource(R.string.book_locked),
            state.message?.let {
                messageText(it, stringResource(R.string.inbox_contact_label), durable = true)
            } ?: stringResource(R.string.book_locked_body),
        ) {
            PromptButton(
                if (state.checkHistoryAfterUnlock) R.string.book_check_history
                else R.string.book_open,
                unlock,
            )
        }
    }
}

/** The start of the two destinations until the first contact. Without [pair] it has no button. */
@Composable
internal fun EmptyDirectory(pair: (() -> Unit)?, modifier: Modifier = Modifier) {
    StatePrompt(
        R.drawable.request_no_contacts,
        stringResource(R.string.book_none),
        stringResource(R.string.inbox_no_contact),
        modifier.padding(horizontal = 24.dp, vertical = 40.dp),
    ) {
        if (pair != null) PromptButton(R.string.pairing_start_title, pair)
    }
}

/**
 * A drawing, a title, a sentence and at most one filled button (docs/DESIGN.md §4). With large text
 * there is no drawing and the button is above the sentence. If not, the button can be fully below a
 * small screen, and nothing shows that the page continues. A low window, such as a phone in
 * landscape, has no drawing for the same reason.
 */
@Composable
private fun StatePrompt(
    drawing: Int,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val largeText = density.fontScale > LARGE_TEXT
    val height = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!largeText && height >= MIN_DRAWING_HEIGHT) {
            Icon(
                painterResource(drawing),
                contentDescription = null,
                Modifier.padding(bottom = 16.dp),
            )
        }
        Text(
            title,
            Modifier.sensitiveData().semantics { heading() },
            style = MaterialTheme.typography.headlineSmall.copy(lineBreak = LineBreak.Heading),
            textAlign = TextAlign.Center,
        )
        if (largeText) Column(Modifier.padding(vertical = 24.dp)) { content() }
        Text(
            message,
            Modifier.sensitiveData()
                .padding(
                    top = if (largeText) 0.dp else 8.dp,
                    bottom = if (largeText) 0.dp else 24.dp,
                )
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
            textAlign = TextAlign.Center,
        )
        if (!largeText) content()
    }
}

@Composable
private fun PromptButton(label: Int, onClick: () -> Unit) {
    Button(onClick, Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(label), textAlign = TextAlign.Center)
    }
}

internal const val LARGE_TEXT = 1.3f
private val MIN_DRAWING_HEIGHT = 480.dp
