// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.TrustState
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The contact who asks, as the contact header shows it (docs/DESIGN.md §4).
 *
 * The caller gives the device name and the trust state from the request. [trust] is the state that
 * the core reports: the screen takes no trust decision (INVARIANTS.md, invariant 1).
 */
@Immutable
data class ReviewContact(
    /** The name of the device of the contact. */
    val deviceName: String,
    /** The trust state of the contact. */
    val trust: TrustState,
    /** The private name that the user gave the contact. It is never part of a request. */
    val localAlias: String? = null,
) {
    override fun toString(): String = "ReviewContact(..)"
}

/** A request and its contact: the content of the review screen and the confirmation step. */
@Immutable data class ReviewModel(val request: PreparedRequest, val contact: ReviewContact)

/**
 * The actions of the decision screens. [close] ends the review without a decision. [reviewAgain]
 * belongs to the host: after a failure the Rust core ended the operation, so the host prepares the
 * request again (docs/DESIGN.md §5.2.3, item 5). [reviewable] is false when the host has no request
 * to prepare again, for example when the session ended: the failure screen then hides "Review
 * again". [send] opens the send screen of the signed answer.
 */
@Immutable
data class DecisionActions(
    val select: (Decision) -> Unit,
    val confirm: () -> Unit,
    val cancelConfirmation: () -> Unit,
    val reviewAgain: () -> Unit,
    val close: () -> Unit,
    val expire: () -> Unit,
    val send: () -> Unit = {},
    val reviewable: Boolean = true,
    val hasHistory: Boolean = false,
    /** The separate approval with the ordinary key (ADR-054), if the flow offers it. */
    val selectOrdinary: (() -> Unit)? = null,
) {
    companion object {
        /**
         * The actions that drive [flow], with the [reviewAgain], [close], and [send] of the host.
         */
        fun of(
            flow: DecisionFlow,
            reviewAgain: () -> Unit,
            close: () -> Unit,
            send: () -> Unit = {},
            reviewable: Boolean = true,
            hasHistory: Boolean = false,
        ): DecisionActions =
            DecisionActions(
                flow::select,
                flow::confirm,
                flow::cancelConfirmation,
                reviewAgain,
                close,
                flow::expire,
                send,
                reviewable,
                hasHistory,
                flow::selectOrdinary.takeIf { flow.offersOrdinaryKey },
            )
    }
}

/**
 * The clock of the device. Its time zone is the current default time zone, so a change of the time
 * zone of the device applies at the next read.
 */
private object DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = Clock.system(zone)

    override fun instant(): Instant = Instant.now()
}

/** The clock of the deadline text. Tests give a fixed clock. */
@Suppress("ComposeCompositionLocalUsage")
val LocalReviewClock: ProvidableCompositionLocal<Clock> = staticCompositionLocalOf { DeviceClock }

/** The label of [decision] for the intent of this request (docs/DESIGN.md §5.2, §6 item 3). */
@Composable
@ReadOnlyComposable
internal fun PreparedRequest.decisionLabel(decision: Decision): String =
    when (decision) {
        Decision.Decline ->
            stringResource(
                if (terms is RequestTerms.PaymentOpinion) R.string.opinion_decline
                else R.string.decision_decline,
            )
        Decision.Approve ->
            when (val terms = terms) {
                is Consent -> stringResource(terms.approvalLabel())
                RequestTerms.ContactCheck -> stringResource(R.string.decision_approve_contact_check)
                is RequestTerms.ClaimConfirmation ->
                    stringResource(R.string.decision_approve_claim, terms.amount)
                is RequestTerms.DetailsConfirmation -> stringResource(terms.detail.approveLabel)
                is RequestTerms.PaymentOpinion -> stringResource(R.string.opinion_approve)
            }
    }
