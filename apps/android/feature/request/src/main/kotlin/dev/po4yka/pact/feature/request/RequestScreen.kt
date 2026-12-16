// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource

/**
 * The screens of one decision: the review, the confirmation step, the wait for the system prompts,
 * the failure, and the signed answer (docs/DESIGN.md §5.2, §5.2.3).
 *
 * A change of [state] replaces the content in one frame: a decision screen adds no transition of
 * its own (docs/DESIGN.md §2.5.1). The top app bar does not collapse (docs/DESIGN.md §9.3).
 */
@Composable
fun RequestScreen(
    model: ReviewModel,
    state: DecisionState,
    actions: DecisionActions,
    modifier: Modifier = Modifier,
) {
    val title =
        when (state) {
            is DecisionState.Signed -> R.string.signed_title
            else -> R.string.review_title
        }
    RequestScaffold(stringResource(title), actions.close.takeIf { state.closable }, modifier) {
        padding ->
        when (state) {
            DecisionState.Reviewing,
            DecisionState.Confirming -> {
                ReviewContent(model, actions.select, padding)
                if (state == DecisionState.Confirming) {
                    ConfirmationDialog(model, actions.confirm, actions.cancelConfirmation)
                }
            }
            is DecisionState.Authorizing -> AuthorizingContent(state, padding)
            is DecisionState.Failed -> FailureContent(model, state.failure, actions, padding)
            is DecisionState.Signed ->
                SignedContent(model, state, actions.send, actions.close, padding)
        }
    }
}

/** The close action leaves the screen only when no system prompt runs. */
private val DecisionState.closable: Boolean
    get() = this !is DecisionState.Authorizing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RequestScaffold(
    title: String,
    close: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (close != null) {
                        IconButton(onClick = close) {
                            Icon(
                                painterResource(R.drawable.request_close),
                                contentDescription = stringResource(R.string.review_close),
                            )
                        }
                    }
                },
            )
        },
        content = content,
    )
}
