// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.StatusContent
import dev.po4yka.pact.core.designsystem.StatusRole
import dev.po4yka.pact.core.designsystem.StatusSymbol
import dev.po4yka.pact.core.designsystem.StatusView
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionFailure

/**
 * The number of system prompts of a decision that needs two (docs/DESIGN.md §5.2.3). The core asks
 * for 1 or 2 prompts. The step line and the line "confirm 2 times" show only for this count, as on
 * iOS. Another count shows no step.
 */
internal const val TWO_PROMPTS: Int = 2

/**
 * The screen under the system prompts (docs/DESIGN.md §5.2.3, item 4): a system progress indicator
 * and the step that comes next. With one prompt, it shows only that the device waits.
 */
@Composable
internal fun AuthorizingContent(state: DecisionState.Authorizing, padding: PaddingValues) {
    val step = state.step
    val text =
        if (step != null && step.total == TWO_PROMPTS) {
            stringResource(R.string.prompt_step, step.position, step.total)
        } else {
            stringResource(R.string.progress_waiting)
        }
    Column(
        Modifier.fillMaxSize().padding(padding).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(
            text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/**
 * A decision without a signed answer (docs/DESIGN.md §5.2.3, items 5 and 6, §5.6): what happened,
 * and that Pact sent no answer. The user can review the request again while its deadline is valid.
 * The note about the deadline is under "Review again", as on iOS. An expired request and an unknown
 * outcome have no such action. "Done" always shows and runs [DecisionActions.close]. It is the
 * primary action when "Review again" is absent, and the secondary action under "Review again"
 * otherwise (docs/DESIGN.md §9.3, §9.4).
 */
@Composable
internal fun FailureContent(
    model: ReviewModel,
    failure: DecisionFailure,
    actions: DecisionActions,
    padding: PaddingValues,
) {
    val now = rememberMinuteNow(model.request.expiresAt)
    val open =
        now.isBefore(model.request.expiresAt) &&
            failure != DecisionFailure.Expired &&
            failure != DecisionFailure.OutcomeUnknown &&
            actions.reviewable
    OutcomeColumn(padding) {
        Text(
            stringResource(failure.title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(stringResource(failure.sentence), style = MaterialTheme.typography.bodyLarge)
        if (failure != DecisionFailure.OutcomeUnknown) {
            Text(
                stringResource(R.string.failure_no_answer),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (open) {
            Button(actions.reviewAgain, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.failure_review_again))
            }
            Text(
                stringResource(R.string.failure_review_again_note),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(actions.close, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.signed_done))
            }
        } else {
            Button(actions.close, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.signed_done))
            }
        }
    }
}

/**
 * The signed answer of the addressee. The status view is neutral: a signed answer is not a verified
 * fact of a result, and the screen shows no success (docs/DESIGN.md §2.1, §2.5).
 */
@Composable
internal fun SignedContent(
    model: ReviewModel,
    state: DecisionState.Signed,
    send: () -> Unit,
    done: () -> Unit,
    padding: PaddingValues,
) {
    val label =
        when (state.answer.decision) {
            Decision.Approve -> R.string.signed_approved
            Decision.Decline -> R.string.signed_declined
        }
    OutcomeColumn(padding) {
        StatusView(
            StatusContent(StatusRole.Neutral, StatusSymbol.Description, stringResource(label)),
            Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.signed_send, model.request.requester),
            Modifier.sensitiveData(),
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(send, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.signed_send_answer))
        }
        OutlinedButton(done, Modifier.fillMaxWidth()) { Text(stringResource(R.string.signed_done)) }
    }
}

@Composable
private fun OutcomeColumn(padding: PaddingValues, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .padding(padding)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        content()
    }
}

@get:StringRes
private val DecisionFailure.title: Int
    get() =
        when (this) {
            DecisionFailure.Cancelled -> R.string.failure_cancelled_title
            DecisionFailure.Failed -> R.string.failure_failed_title
            DecisionFailure.Timeout -> R.string.failure_timeout_title
            DecisionFailure.Lockout -> R.string.failure_lockout_title
            DecisionFailure.Unavailable -> R.string.failure_unavailable_title
            DecisionFailure.Expired -> R.string.failure_expired_title
            DecisionFailure.OutcomeUnknown -> R.string.failure_unknown_title
            DecisionFailure.Internal -> R.string.failure_internal_title
        }

@get:StringRes
private val DecisionFailure.sentence: Int
    get() =
        when (this) {
            DecisionFailure.Cancelled -> R.string.failure_cancelled
            DecisionFailure.Failed -> R.string.failure_failed
            DecisionFailure.Timeout -> R.string.failure_timeout
            DecisionFailure.Lockout -> R.string.failure_lockout
            DecisionFailure.Unavailable -> R.string.failure_unavailable
            DecisionFailure.Expired -> R.string.failure_expired
            DecisionFailure.OutcomeUnknown -> R.string.failure_unknown
            DecisionFailure.Internal -> R.string.failure_internal
        }
