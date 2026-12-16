// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialContactLink
import dev.po4yka.pact.core.ffi.generated.trial.TrialDecision
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialFactStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialFactSubject
import dev.po4yka.pact.core.ffi.generated.trial.TrialFreshnessProfile
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntent
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntentKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialKeyDataStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialResult
import dev.po4yka.pact.core.ffi.generated.trial.TrialResultFact
import dev.po4yka.pact.core.ffi.generated.trial.TrialReview
import dev.po4yka.pact.core.ffi.generated.trial.TrialReviewTerms
import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrialMappingTest {
    private val id = ByteArray(OPERATION_ID_SIZE) { it.toByte() }

    @Test
    fun reviewCopiesEachValue() {
        val review =
            TrialReview(
                operationId = id,
                requester = "A1B2 C3D4",
                requesterDevice = "Phone",
                requesterTrust = TrialTrustState.CHANGE_PENDING,
                terms = TrialReviewTerms.CONTACT_CHECK,
                freshness = TrialFreshnessProfile.DEFERRED,
                expiresAt = DEADLINE,
                keyData = TrialKeyDataStatus.NOT_CURRENT,
                permittedDecisions = listOf(TrialDecision.APPROVE, TrialDecision.DECLINE),
                authorizationPrompts = 2u,
                firstApprovalCommitted = true,
                trustedConfirmationRequired = false,
            )

        val model = review.toModel()

        assertEquals(OperationId(id), model.operationId)
        assertEquals("A1B2 C3D4", model.requester)
        assertEquals("Phone", model.requesterDevice)
        assertEquals(TrustState.ChangePending, model.requesterTrust)
        assertEquals(RequestTerms.ContactCheck, model.terms)
        assertEquals(Freshness.Deferred, model.freshness)
        assertEquals(DEADLINE, model.expiresAt)
        assertEquals(KeyData.NotCurrent, model.keyData)
        assertEquals(listOf(Decision.Approve, Decision.Decline), model.permittedDecisions)
        assertEquals(2, model.authorizationPrompts)
        assertEquals(true, model.firstApprovalCommitted)
    }

    @Test
    fun eachTrustStateOfTheCoreHasItsOwnModelValue() {
        val mapped =
            TrialTrustState.entries.map { state ->
                TrialReview(
                        operationId = id,
                        requester = "A",
                        requesterDevice = "D",
                        requesterTrust = state,
                        terms = TrialReviewTerms.CONTACT_CHECK,
                        freshness = TrialFreshnessProfile.INTERACTIVE,
                        expiresAt = DEADLINE,
                        keyData = TrialKeyDataStatus.CURRENT,
                        permittedDecisions = listOf(TrialDecision.DECLINE),
                        authorizationPrompts = 1u,
                        firstApprovalCommitted = false,
                        trustedConfirmationRequired = false,
                    )
                    .toModel()
                    .requesterTrust
            }
        assertEquals(TrustState.entries, mapped)
    }

    @Test
    fun resultCopiesEachFact() {
        val result =
            TrialResult(facts = trialFacts(), headline = 2u, decision = TrialDecision.DECLINE)

        val model = result.toModel()

        assertEquals(modelFacts(), model.facts)
        assertEquals(2, model.headline)
        assertEquals(Decision.Decline, model.decision)
    }

    private fun trialFacts(): List<TrialResultFact> =
        listOf(
            fact(
                TrialFactSubject.ContactLink(TrialContactLink.VERIFIED_IN_PERSON),
                TrialFactStatus.CONFIRMED,
            ),
            fact(TrialFactSubject.ResponseOwner, TrialFactStatus.CONFIRMED),
            fact(
                TrialFactSubject.Meaning(TrialIntentKind.CONTACT_CHECK, TrialDecision.APPROVE),
                TrialFactStatus.NEEDS_ATTENTION,
            ),
            fact(
                TrialFactSubject.Freshness(TrialFreshnessProfile.DEFERRED, DELAY.toULong()),
                TrialFactStatus.FAILED,
            ),
            fact(
                TrialFactSubject.KeyData(TrialKeyDataStatus.CURRENT),
                TrialFactStatus.NOT_CHECKED,
            ),
            fact(TrialFactSubject.TrustedDisplay, TrialFactStatus.CONFIRMED),
        )

    private fun modelFacts(): List<ResultFact> =
        listOf(
            ResultFact(FactSubject.ContactLink(true), FactStatus.Confirmed),
            ResultFact(FactSubject.ResponseOwner, FactStatus.Confirmed),
            ResultFact(FactSubject.Meaning(false, Decision.Approve), FactStatus.NeedsAttention),
            ResultFact(FactSubject.Fresh(Freshness.Deferred, DELAY), FactStatus.Failed),
            ResultFact(FactSubject.Keys(KeyData.Current), FactStatus.NotChecked),
            ResultFact(FactSubject.TrustedDisplay, FactStatus.Confirmed),
        )

    @Test
    fun resultWithoutHeadlineOrDecision() {
        val model = TrialResult(emptyList(), null, null).toModel()

        assertNull(model.headline)
        assertNull(model.decision)
    }

    @Test
    fun decisionFailureFollowsTheTrialError() {
        assertEquals(DecisionFailure.Cancelled, TrialException.Cancelled().toDecisionFailure(null))
        assertEquals(DecisionFailure.Expired, TrialException.Stale().toDecisionFailure(null))
        assertEquals(
            DecisionFailure.Unavailable,
            TrialException.Unavailable().toDecisionFailure(null),
        )
        assertEquals(DecisionFailure.Failed, TrialException.Rejected().toDecisionFailure(null))
        assertEquals(
            DecisionFailure.OutcomeUnknown,
            TrialException.OutcomeUnknown().toDecisionFailure(null),
        )
        assertEquals(
            DecisionFailure.Internal,
            TrialException.InternalFailure().toDecisionFailure(null),
        )
    }

    @Test
    fun storedSignerFailureWins() {
        assertEquals(
            DecisionFailure.Lockout,
            TrialException.Unavailable().toDecisionFailure(DecisionFailure.Lockout),
        )
        assertEquals(
            DecisionFailure.Timeout,
            TrialException.Cancelled().toDecisionFailure(DecisionFailure.Timeout),
        )
    }

    @Test
    fun requestFailureFollowsTheTrialError() {
        assertEquals(RequestFailure.Rejected, TrialException.Rejected().toRequestFailure())
        assertEquals(RequestFailure.Stale, TrialException.Stale().toRequestFailure())
        assertEquals(RequestFailure.Unavailable, TrialException.Unavailable().toRequestFailure())
        assertEquals(RequestFailure.Cancelled, TrialException.Cancelled().toRequestFailure())
        assertEquals(
            RequestFailure.OutcomeUnknown,
            TrialException.OutcomeUnknown().toRequestFailure(),
        )
        assertEquals(RequestFailure.Internal, TrialException.InternalFailure().toRequestFailure())
    }

    @Test
    fun onlyAnIntentThatTheTrialPathDoesNotRunKeepsTheExchange() {
        assertTrue(keepsExchange(TrialIntent.CLAIM_CONFIRMATION, TrialException.Unavailable()))
        assertFalse(keepsExchange(TrialIntent.CONTACT_CHECK, TrialException.Unavailable()))
        assertFalse(keepsExchange(TrialIntent.CONTACT_CHECK, TrialException.Stale()))
        assertFalse(keepsExchange(TrialIntent.CLAIM_CONFIRMATION, TrialException.Stale()))
        assertFalse(keepsExchange(TrialIntent.CONTACT_CHECK, TrialException.Cancelled()))
    }

    private fun fact(subject: TrialFactSubject, status: TrialFactStatus): TrialResultFact =
        TrialResultFact(subject, status)
}

private const val OPERATION_ID_SIZE = 32
private const val DELAY = 90L
private val DEADLINE: Instant = Instant.ofEpochSecond(1_000L)
