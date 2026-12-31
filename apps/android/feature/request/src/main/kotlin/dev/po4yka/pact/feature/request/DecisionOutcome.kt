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
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.RequestTerms
import java.util.Date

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

private val NOT_REVIEWABLE =
    setOf(DecisionFailure.Expired, DecisionFailure.OutcomeUnknown, DecisionFailure.NotOpen)

@Composable
private fun failureSentence(failed: DecisionState.Failed, hasHistory: Boolean): String {
    val opens = failed.opensAt?.let { dateTimeFormat().format(Date.from(it)) }
    if (opens != null) return stringResource(R.string.request_not_open, opens)
    val unknown = failed.failure == DecisionFailure.OutcomeUnknown && !hasHistory
    return stringResource(
        if (unknown) R.string.failure_unknown_session else failed.failure.sentence,
    )
}

/** Never offer a new decision if the result is unknown. */
@Composable
internal fun FailureContent(
    model: ReviewModel,
    failed: DecisionState.Failed,
    actions: DecisionActions,
    padding: PaddingValues,
) {
    val failure = failed.failure
    val now = rememberMinuteNow(model.request.expiresAt)
    val open =
        now.isBefore(model.request.expiresAt) && failure !in NOT_REVIEWABLE && actions.reviewable
    OutcomeColumn(padding) {
        Text(
            stringResource(failure.title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            failureSentence(failed, actions.hasHistory),
            style = MaterialTheme.typography.bodyLarge,
        )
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
                Text(
                    stringResource(
                        if (failure == DecisionFailure.OutcomeUnknown) R.string.back_to_requests
                        else R.string.signed_done,
                    ),
                )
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
    val opinion = model.request.terms is RequestTerms.PaymentOpinion
    val label =
        when (state.answer.decision) {
            Decision.Approve ->
                if (opinion) R.string.history_no_objection else R.string.signed_approved
            Decision.Decline ->
                if (opinion) R.string.history_advised_against else R.string.signed_declined
        }
    OutcomeColumn(padding) {
        StatusView(
            StatusContent(StatusRole.Neutral, StatusSymbol.Description, stringResource(label)),
            Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.signed_send),
            style = MaterialTheme.typography.bodyLarge,
        )
        RequestIdentity(model)
        Button(send, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.signed_send_answer))
        }
        OutlinedButton(done, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.back_to_requests))
        }
    }
}

@Composable
internal fun OutcomeColumn(padding: PaddingValues, content: @Composable () -> Unit) {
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
            DecisionFailure.NotOpen -> R.string.request_not_open_title
            DecisionFailure.BiometricKeyEnded -> R.string.biometric_key_stopped_title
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
            DecisionFailure.NotOpen -> R.string.request_not_open_title
            DecisionFailure.BiometricKeyEnded -> R.string.biometric_key_stopped
        }
