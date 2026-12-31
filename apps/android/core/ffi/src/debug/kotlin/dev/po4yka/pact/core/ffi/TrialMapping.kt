// SPDX-License-Identifier: MPL-2.0

@file:Suppress("TooManyFunctions")

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialBiometricKey
import dev.po4yka.pact.core.ffi.generated.trial.TrialContactLink
import dev.po4yka.pact.core.ffi.generated.trial.TrialDecision
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialFactStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialFactSubject
import dev.po4yka.pact.core.ffi.generated.trial.TrialFreshnessProfile
import dev.po4yka.pact.core.ffi.generated.trial.TrialKeyDataStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialPublicKeys
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrProgress
import dev.po4yka.pact.core.ffi.generated.trial.TrialResult
import dev.po4yka.pact.core.ffi.generated.trial.TrialReview
import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustState
import java.time.Instant
import kotlinx.collections.immutable.toImmutableList

/**
 * Copies the `TrialReview` record of the trial path (ADR-038) into the model of the screens. The
 * copy changes no value and takes no decision. The core knows that the phone has no biometric key
 * that can sign, and only the signer knows from [keyEnded] why there is none.
 */
internal fun TrialReview.toModel(keyEnded: () -> Boolean): PreparedRequest =
    PreparedRequest(
        historyRef = historyRef?.let(::HistoryRef),
        operationId = OperationId(operationId),
        requester = requesterFingerprint,
        requesterFingerprint = requesterFingerprint,
        requesterDevice = requesterDevice,
        requesterTrust = requesterTrust.toModel(),
        terms = terms.toModel(),
        freshness = freshness.toModel(),
        expiresAt = expiresAt,
        keyData = keyData.toModel(),
        permittedDecisions = permittedDecisions.map { it.toModel() }.toImmutableList(),
        authorizationPrompts = authorizationPrompts.toInt(),
        firstApprovalCommitted = firstApprovalCommitted,
        biometricKey =
            when (biometricKey) {
                TrialBiometricKey.NOT_USED -> BiometricUse.NotUsed
                TrialBiometricKey.READY -> BiometricUse.Ready
                TrialBiometricKey.MISSING -> BiometricUse.Unusable(absence(keyEnded))
                TrialBiometricKey.REPLACED -> BiometricUse.Unusable(BiometricKeyProblem.Replaced)
                TrialBiometricKey.UNREADABLE -> BiometricUse.Unusable(BiometricKeyProblem.Unknown)
            },
    )

private fun absence(keyEnded: () -> Boolean): BiometricKeyProblem =
    try {
        if (keyEnded()) BiometricKeyProblem.Ended else BiometricKeyProblem.Off
    } catch (_: DecisionException) {
        BiometricKeyProblem.Unknown
    }

/** Copies the `TrialResult` record of the trial path into the model of the result screen. */
internal fun TrialResult.toModel(): ResponseResult =
    ResponseResult(
        facts =
            facts.map { ResultFact(it.subject.toModel(), it.status.toModel()) }.toImmutableList(),
        headline = headline?.toInt(),
        decision = decision?.toModel(),
    )

internal fun TrialDecision.toModel(): Decision =
    when (this) {
        TrialDecision.APPROVE -> Decision.Approve
        TrialDecision.DECLINE -> Decision.Decline
    }

internal fun Decision.toTrial(): TrialDecision =
    when (this) {
        Decision.Approve -> TrialDecision.APPROVE
        Decision.Decline -> TrialDecision.DECLINE
    }

internal fun ApprovalPublicKeys.toTrial(): TrialPublicKeys = TrialPublicKeys(classic, quantum)

/**
 * The failure of a decision. A failure that the signer reported ([signerFailure]) wins, because the
 * Rust core sees only a cancel or an unavailable key.
 */
internal fun TrialException.toDecisionFailure(signerFailure: DecisionFailure?): DecisionFailure =
    signerFailure
        ?: when (this) {
            is TrialException.Cancelled -> DecisionFailure.Cancelled
            is TrialException.Stale -> DecisionFailure.Expired
            is TrialException.Unavailable -> DecisionFailure.Unavailable
            is TrialException.Rejected -> DecisionFailure.Failed
            is TrialException.OutcomeUnknown -> DecisionFailure.OutcomeUnknown
            is TrialException.InternalFailure -> DecisionFailure.Internal
            is TrialException.NotOpen -> DecisionFailure.NotOpen
        }

internal fun TrialException.opensAt(): Instant? =
    (this as? TrialException.NotOpen)?.let { Instant.ofEpochMilli(it.opensMillis.toLong()) }

internal fun TrialException.toRequestFailure(): RequestFailure =
    when (this) {
        is TrialException.Rejected -> RequestFailure.Rejected
        is TrialException.Stale -> RequestFailure.Stale
        is TrialException.Unavailable -> RequestFailure.Unavailable
        is TrialException.Cancelled -> RequestFailure.Cancelled
        is TrialException.OutcomeUnknown -> RequestFailure.OutcomeUnknown
        is TrialException.InternalFailure -> RequestFailure.Internal
        is TrialException.NotOpen -> RequestFailure.NotOpen
    }

/** Copies the progress of a QR transfer. */
internal fun TrialQrProgress.toModel(): QrProgress =
    QrProgress(read.toInt(), total.toInt(), complete)

internal fun QrKind.toTrial(): TrialQrKind =
    when (this) {
        QrKind.Offer -> TrialQrKind.OFFER
        QrKind.Confirmation -> TrialQrKind.CONFIRMATION
        QrKind.Capsule -> TrialQrKind.CAPSULE
        QrKind.Reply -> TrialQrKind.REPLY
        QrKind.Emergency -> TrialQrKind.EMERGENCY
    }

private fun TrialFreshnessProfile.toModel(): Freshness =
    when (this) {
        TrialFreshnessProfile.INTERACTIVE -> Freshness.Interactive
        TrialFreshnessProfile.DEFERRED -> Freshness.Deferred
    }

private fun TrialKeyDataStatus.toModel(): KeyData =
    when (this) {
        TrialKeyDataStatus.CURRENT -> KeyData.Current
        TrialKeyDataStatus.NOT_CURRENT -> KeyData.NotCurrent
    }

private fun TrialFactSubject.toModel(): FactSubject =
    when (this) {
        is TrialFactSubject.ContactLink ->
            FactSubject.ContactLink(
                when (link) {
                    TrialContactLink.VERIFIED_IN_PERSON -> FactSubject.ContactLink.Origin.InPerson
                    TrialContactLink.INTRODUCED -> FactSubject.ContactLink.Origin.Introduced
                    TrialContactLink.NOT_VERIFIED -> FactSubject.ContactLink.Origin.Unverified
                },
            )
        TrialFactSubject.ResponseOwner -> FactSubject.ResponseOwner
        is TrialFactSubject.Meaning -> FactSubject.Meaning(intent.toModel(), decision?.toModel())
        is TrialFactSubject.Freshness ->
            FactSubject.Fresh(profile.toModel(), delaySeconds?.toLong())
        is TrialFactSubject.KeyData -> FactSubject.Keys(status.toModel())
        TrialFactSubject.TrustedDisplay -> FactSubject.TrustedDisplay
        is TrialFactSubject.Authorization -> FactSubject.Authorization(biometric)
    }

private fun TrialFactStatus.toModel(): FactStatus =
    when (this) {
        TrialFactStatus.CONFIRMED -> FactStatus.Confirmed
        TrialFactStatus.NEEDS_ATTENTION -> FactStatus.NeedsAttention
        TrialFactStatus.FAILED -> FactStatus.Failed
        TrialFactStatus.NOT_CHECKED -> FactStatus.NotChecked
        TrialFactStatus.STATED -> FactStatus.Stated
    }

private fun TrialTrustState.toModel(): TrustState =
    when (this) {
        TrialTrustState.UNVERIFIED -> TrustState.Unverified
        TrialTrustState.VERIFIED -> TrustState.Verified
        TrialTrustState.CHANGE_PENDING -> TrustState.ChangePending
        TrialTrustState.STALE -> TrustState.Stale
        TrialTrustState.SUSPENDED -> TrustState.Suspended
        TrialTrustState.REVOKED -> TrustState.Revoked
        TrialTrustState.RECOVERY_PENDING -> TrustState.RecoveryPending
        TrialTrustState.INTRODUCED -> TrustState.Introduced
        TrialTrustState.REMOTE -> TrustState.Remote
    }
