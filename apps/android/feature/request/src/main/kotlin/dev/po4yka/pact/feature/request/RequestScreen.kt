// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex

/**
 * The screens of one decision: the review, the confirmation step, the wait for the system prompts,
 * the failure, and the signed answer (docs/DESIGN.md §5.2, §5.2.3).
 *
 * A change of [state] replaces the content in one frame: a decision screen adds no transition of
 * its own (docs/DESIGN.md §2.5.1). The top app bar does not collapse (docs/DESIGN.md §9.3).
 *
 * On the review, TalkBack starts at the contact header: the top app bar comes after the content in
 * the traversal order, and no decision button comes first (docs/DESIGN.md §5.2).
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
    RequestScaffold(
        stringResource(title),
        actions.close.takeIf { state.closable },
        modifier,
        contentFirst = state.reviewing,
    ) { padding ->
        when (state) {
            DecisionState.Reviewing,
            DecisionState.Confirming,
            DecisionState.ConfirmingWithoutBiometricKey ->
                ActiveReview(model, state, actions, padding)
            DecisionState.Expired -> ExpiredReview(actions.close, padding)
            is DecisionState.Authorizing -> AuthorizingContent(state, padding)
            is DecisionState.Failed -> FailureContent(model, state, actions, padding)
            is DecisionState.Signed ->
                SignedContent(model, state, actions.send, actions.close, padding)
        }
    }
}

/** Expiration never submits a decision or interrupts a running system prompt. */
@Composable
private fun ActiveReview(
    model: ReviewModel,
    state: DecisionState,
    actions: DecisionActions,
    padding: PaddingValues,
) {
    val deadline = model.request.expiresAt
    val now = rememberMinuteNow(deadline)
    val clock = LocalReviewClock.current
    fun whileOpen(action: () -> Unit) {
        if (clock.instant() < deadline) action() else actions.expire()
    }
    if (now >= deadline) {
        SideEffect(actions.expire)
        ExpiredReview(actions.close, padding)
    } else {
        val ordinary = actions.selectOrdinary?.let { select -> { whileOpen(select) } }
        ReviewContent(
            model,
            now,
            { decision -> whileOpen { actions.select(decision) } },
            padding,
            ordinary,
        )
        if (state.confirming) {
            ConfirmationDialog(
                model,
                { whileOpen(actions.confirm) },
                actions.cancelConfirmation,
                withoutBiometricKey = state == DecisionState.ConfirmingWithoutBiometricKey,
            )
        }
    }
}

@Composable
private fun ExpiredReview(close: () -> Unit, padding: PaddingValues) {
    OutcomeColumn(padding) {
        Text(
            stringResource(R.string.deadline_expired),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(stringResource(R.string.review_time_up))
        Button(close, Modifier.fillMaxWidth()) { Text(stringResource(R.string.review_close)) }
    }
}

/** The close action leaves the screen only when no system prompt runs. */
private val DecisionState.closable: Boolean
    get() = this !is DecisionState.Authorizing

/** The review and its confirmation step show the contact header. */
private val DecisionState.reviewing: Boolean
    get() = this == DecisionState.Reviewing || confirming

/**
 * The position of the top app bar in the traversal order of TalkBack when the content comes first:
 * after the content, whose index is 0.
 */
private const val TOP_BAR_AFTER_CONTENT: Float = 1f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RequestScaffold(
    title: String,
    close: (() -> Unit)?,
    modifier: Modifier = Modifier,
    contentFirst: Boolean = false,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                modifier =
                    if (contentFirst) {
                        Modifier.semantics {
                            isTraversalGroup = true
                            traversalIndex = TOP_BAR_AFTER_CONTENT
                        }
                    } else {
                        Modifier
                    },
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
