// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.ApprovalResult as FfiApprovalResult
import dev.po4yka.pact.core.ffi.generated.ContactDetail as FfiContactDetail
import dev.po4yka.pact.core.ffi.generated.ContactLink as FfiContactLink
import dev.po4yka.pact.core.ffi.generated.Decision as FfiDecision
import dev.po4yka.pact.core.ffi.generated.FactStatus as FfiFactStatus
import dev.po4yka.pact.core.ffi.generated.FactSubject as FfiFactSubject
import dev.po4yka.pact.core.ffi.generated.FreshnessProfile as FfiFreshness
import dev.po4yka.pact.core.ffi.generated.IntentKind as FfiIntentKind
import dev.po4yka.pact.core.ffi.generated.KeyDataStatus as FfiKeyData
import dev.po4yka.pact.core.ffi.generated.PaymentClaim
import dev.po4yka.pact.core.ffi.generated.PaymentDetails as FfiPaymentDetails
import dev.po4yka.pact.core.ffi.generated.PreparedApproval as FfiPreparedApproval
import dev.po4yka.pact.core.ffi.generated.ReviewTerms as FfiReviewTerms
import dev.po4yka.pact.core.ffi.generated.TrustState as FfiTrustState
import kotlinx.collections.immutable.toImmutableList

/**
 * Copies the `PreparedApproval` record of `pact-ffi` (ADR-037) into the model of the screens. The
 * copy changes no value and takes no decision.
 */
internal fun FfiPreparedApproval.toModel(): PreparedRequest =
    PreparedRequest(
        operationId = OperationId(operationId.bytes),
        requester = requester,
        requesterDevice = requesterDevice,
        requesterTrust = requesterTrust.toModel(),
        terms = terms.toModel(),
        freshness = freshness.toModel(),
        expiresAt = expiresAt,
        keyData = keyData.toModel(),
        permittedDecisions = permittedDecisions.map { it.toModel() }.toImmutableList(),
        authorizationPrompts = authorizationPrompts.toInt(),
        firstApprovalCommitted = firstApprovalCommitted,
    )

/** Copies the `ApprovalResult` record of `pact-ffi` into the model of the result screen. */
internal fun FfiApprovalResult.toModel(): ResponseResult =
    ResponseResult(
        facts =
            facts.map { ResultFact(it.subject.toModel(), it.status.toModel()) }.toImmutableList(),
        headline = headline?.toInt(),
        decision = decision?.toModel(),
    )

internal fun FfiDecision.toModel(): Decision =
    when (this) {
        FfiDecision.APPROVE -> Decision.Approve
        FfiDecision.DECLINE -> Decision.Decline
    }

private fun FfiReviewTerms.toModel(): RequestTerms =
    when (this) {
        FfiReviewTerms.ContactCheck -> RequestTerms.ContactCheck
        is FfiReviewTerms.ClaimConfirmation -> claim.toModel()
        is FfiReviewTerms.DetailsConfirmation -> RequestTerms.DetailsConfirmation(detail.toModel())
        is FfiReviewTerms.PaymentOpinion ->
            RequestTerms.PaymentOpinion(claim.toModel(), claimedRequester)
    }

private fun FfiContactDetail.toModel(): ContactDetail =
    when (this) {
        is FfiContactDetail.PhoneNumber -> ContactDetail.PhoneNumber(number)
        is FfiContactDetail.BankAccount -> ContactDetail.BankAccount(grouped)
    }

internal fun PaymentClaim.toModel(): RequestTerms.ClaimConfirmation =
    RequestTerms.ClaimConfirmation(
        amount = amount,
        currencyCode = currencyCode,
        payeeName = payeeName,
        account =
            when (val details = paymentDetails) {
                is FfiPaymentDetails.BankAccount -> details.grouped
            },
        purpose = purpose,
    )

private fun FfiFreshness.toModel(): Freshness =
    when (this) {
        FfiFreshness.INTERACTIVE -> Freshness.Interactive
        FfiFreshness.DEFERRED -> Freshness.Deferred
    }

private fun FfiKeyData.toModel(): KeyData =
    when (this) {
        FfiKeyData.CURRENT -> KeyData.Current
        FfiKeyData.NOT_CURRENT -> KeyData.NotCurrent
    }

private fun FfiFactSubject.toModel(): FactSubject =
    when (this) {
        is FfiFactSubject.ContactLink ->
            FactSubject.ContactLink(link == FfiContactLink.VERIFIED_IN_PERSON)
        FfiFactSubject.ResponseOwner -> FactSubject.ResponseOwner
        is FfiFactSubject.Meaning ->
            FactSubject.Meaning(
                when (intent) {
                    FfiIntentKind.CONTACT_CHECK -> RequestKind.ContactCheck
                    FfiIntentKind.CLAIM_CONFIRMATION -> RequestKind.ClaimConfirmation
                    FfiIntentKind.DETAILS_CONFIRMATION -> RequestKind.DetailsConfirmation
                    FfiIntentKind.PAYMENT_OPINION -> RequestKind.PaymentOpinion
                },
                decision?.toModel(),
            )
        is FfiFactSubject.Freshness -> FactSubject.Fresh(profile.toModel(), delaySeconds?.toLong())
        is FfiFactSubject.KeyData -> FactSubject.Keys(status.toModel())
        FfiFactSubject.TrustedDisplay -> FactSubject.TrustedDisplay
    }

private fun FfiFactStatus.toModel(): FactStatus =
    when (this) {
        FfiFactStatus.CONFIRMED -> FactStatus.Confirmed
        FfiFactStatus.NEEDS_ATTENTION -> FactStatus.NeedsAttention
        FfiFactStatus.FAILED -> FactStatus.Failed
        FfiFactStatus.NOT_CHECKED -> FactStatus.NotChecked
    }

private fun FfiTrustState.toModel(): TrustState =
    when (this) {
        FfiTrustState.UNVERIFIED -> TrustState.Unverified
        FfiTrustState.VERIFIED -> TrustState.Verified
        FfiTrustState.CHANGE_PENDING -> TrustState.ChangePending
        FfiTrustState.STALE -> TrustState.Stale
        FfiTrustState.SUSPENDED -> TrustState.Suspended
        FfiTrustState.REVOKED -> TrustState.Revoked
        FfiTrustState.RECOVERY_PENDING -> TrustState.RecoveryPending
    }
