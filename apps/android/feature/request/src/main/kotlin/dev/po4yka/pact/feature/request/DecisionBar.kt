// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.PreparedRequest

/** Below this width per unit of font scale, the buttons stack with the same width. */
private val ROW_WIDTH = 320.dp

/**
 * The decision bar (docs/DESIGN.md §5.2, §9.3): one button for each permitted decision, in the
 * order of the request. Approve is a filled [Button]. Each other decision is an [OutlinedButton] of
 * the same size. The buttons are in a [Row] with equal width, and they stack vertically in a narrow
 * window or at a large font scale.
 *
 * No button has the initial focus, and the Return key selects no decision. Decline is always
 * enabled and has no input protection (docs/DESIGN.md §5.2.2).
 */
@Composable
internal fun DecisionBar(
    request: PreparedRequest,
    select: (Decision) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val stacked = maxWidth < ROW_WIDTH * LocalDensity.current.fontScale
        val button: @Composable (Decision, Modifier) -> Unit = { decision, buttonModifier ->
            DecisionButton(request.decisionLabel(decision), decision, buttonModifier) {
                select(decision)
            }
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                request.permittedDecisions.forEach { button(it, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(
                Modifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                request.permittedDecisions.forEach {
                    button(it, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
internal fun DecisionButton(
    label: String,
    decision: Decision,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val content: @Composable () -> Unit = { Text(label, textAlign = TextAlign.Center) }
    val guarded = modifier.ignoreReturnKey()
    if (decision == Decision.Approve) {
        Button(onClick, guarded, enabled = enabled) { content() }
    } else {
        OutlinedButton(onClick, guarded, enabled = enabled) { content() }
    }
}

/** The Return key does not select a decision (docs/DESIGN.md §5.2). */
internal fun Modifier.ignoreReturnKey(): Modifier = onPreviewKeyEvent {
    it.key == Key.Enter || it.key == Key.NumPadEnter
}
