// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialBiometricKey
import dev.po4yka.pact.core.ffi.generated.trial.TrialContactLink
import dev.po4yka.pact.core.ffi.generated.trial.TrialDecision
import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialFactStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialFactSubject
import dev.po4yka.pact.core.ffi.generated.trial.TrialFreshnessProfile
import dev.po4yka.pact.core.ffi.generated.trial.TrialHistory
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntent
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntentKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialKeyDataStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialPayment
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrKind
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrProgress
import dev.po4yka.pact.core.ffi.generated.trial.TrialRemoteVerification
import dev.po4yka.pact.core.ffi.generated.trial.TrialResult
import dev.po4yka.pact.core.ffi.generated.trial.TrialResultFact
import dev.po4yka.pact.core.ffi.generated.trial.TrialReview
import dev.po4yka.pact.core.ffi.generated.trial.TrialReviewTerms
import dev.po4yka.pact.core.ffi.generated.trial.TrialStatus
import dev.po4yka.pact.core.ffi.generated.trial.TrialTrustState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@Suppress("TooManyFunctions") // One test for each mapping.
class TrialMappingTest {
    private val id = ByteArray(OPERATION_ID_SIZE) { it.toByte() }

    @Test
    fun historyKeepsThePaymentKindAfterTheTermsExpire() {
        val payment = TrialPayment("500.00 GEL", "GEL", "Dana", "Ab01 0012", "Rent")
        val history =
            TrialHistory(
                id,
                null,
                id,
                "Phone",
                false,
                1uL,
                TrialStatus.APPROVED,
                payment,
                true,
                "A1B2 C3D4",
                TrialIntentKind.CLAIM_CONFIRMATION,
                null,
            )
        val ref = HistoryRef(id.copyOf())
        val incoming = history.copy(incoming = true).toModel()
        val other = history.copy(incoming = true, historyRef = ByteArray(id.size)).toModel()
        assertEquals(ref, incoming.historyRef)
        assertEquals(incoming, ref.match(listOf(other, incoming)))
        assertNull(ref.match(listOf(incoming, incoming)))
        assertNull(ref.match(listOf(history.toModel(), other)))
        assertEquals("A1B2 C3D4", history.toModel().deviceId)
        assertEquals(payment.toModel(), history.toModel().terms)
        val expired = history.copy(payment = null)
        assertEquals(RequestKind.ClaimConfirmation, expired.toModel().kind)
        assertNull(expired.toModel().terms)
        assertNull(expired.toModel().remote)
        val check =
            expired.copy(
                remote = TrialRemoteVerification("Signal", 1uL),
                isPayment = false,
                kind = TrialIntentKind.CONTACT_CHECK,
            )
        assertEquals(RequestKind.ContactCheck, check.toModel().kind)
        assertEquals("Signal", check.toModel().remote)
    }

    @Test
    fun revocationKeepsTheReviewedEventAndPairing() {
        val packet = byteArrayOf(1)
        val relationship = byteArrayOf(2)
        val preview = RevocationPreview(packet, SavedContact(relationship, "Phone", "ABCD"))
        packet.fill(0)
        relationship.fill(0)
        preview.event().fill(0)
        preview.id().fill(0)
        assertEquals(1.toByte(), preview.event().single())
        assertEquals(2.toByte(), preview.id().single())
        assertEquals("Phone", preview.name)
        assertEquals("ABCD", preview.deviceId)
    }

    @Test
    fun reviewCopiesEachValue() {
        val review = trialReview()

        val model = review.toModel { false }

        assertEquals(HistoryRef(id.copyOf()), model.historyRef)
        assertEquals(OperationId(id), model.operationId)
        assertEquals("A1B2 C3D4", model.requester)
        assertEquals("A1B2 C3D4", model.requesterFingerprint)
        assertEquals("Phone", model.requesterDevice)
        assertEquals(TrustState.ChangePending, model.requesterTrust)
        assertEquals(RequestTerms.ContactCheck, model.terms)
        assertEquals(Freshness.Deferred, model.freshness)
        assertEquals(DEADLINE, model.expiresAt)
        assertEquals(KeyData.NotCurrent, model.keyData)
        assertEquals(listOf(Decision.Approve, Decision.Decline), model.permittedDecisions)
        assertEquals(2, model.authorizationPrompts)
        assertEquals(true, model.firstApprovalCommitted)
        val payment = TrialPayment("500.00 GEL", "GEL", "Dana", "Ab01 0012", "Rent")
        val claim = review.copy(terms = TrialReviewTerms.ClaimConfirmation(payment))
        assertEquals(
            RequestTerms.ClaimConfirmation("500.00 GEL", "GEL", "Dana", "Ab01 0012", "Rent"),
            claim.toModel { false }.terms,
        )
    }

    @Test
    fun eachReasonOfAKeyThatCannotSignHasItsOwnModelValue() {
        val review = trialReview()
        val missing = review.copy(biometricKey = TrialBiometricKey.MISSING)
        val replaced = review.copy(biometricKey = TrialBiometricKey.REPLACED)
        assertEquals(
            listOf(
                    BiometricKeyProblem.Ended,
                    BiometricKeyProblem.Off,
                    BiometricKeyProblem.Unknown,
                    BiometricKeyProblem.Replaced,
                    BiometricKeyProblem.Unknown,
                )
                .map(BiometricUse::Unusable),
            listOf(
                    missing.toModel { true },
                    missing.toModel { false },
                    missing.toModel { throw DecisionException(DecisionFailure.Unavailable) },
                    replaced.toModel { false },
                    review.copy(biometricKey = TrialBiometricKey.UNREADABLE).toModel { false },
                )
                .map { it.biometricKey },
        )
    }

    @Test
    fun eachTrustStateOfTheCoreHasItsOwnModelValue() {
        val mapped =
            TrialTrustState.entries.map { state ->
                TrialReview(
                        historyRef = null,
                        operationId = id,
                        requesterFingerprint = "A",
                        requesterDevice = "D",
                        requesterTrust = state,
                        terms = TrialReviewTerms.ContactCheck,
                        freshness = TrialFreshnessProfile.INTERACTIVE,
                        expiresAt = DEADLINE,
                        keyData = TrialKeyDataStatus.CURRENT,
                        permittedDecisions = listOf(TrialDecision.DECLINE),
                        authorizationPrompts = 1u,
                        firstApprovalCommitted = false,
                        trustedConfirmationRequired = false,
                        biometricKey = TrialBiometricKey.NOT_USED,
                    )
                    .toModel { false }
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

    @Test
    fun anIntroductionCarriesAnExplicitWarningEvenOnApproval() {
        val link = TrialFactSubject.ContactLink(TrialContactLink.INTRODUCED)
        val result =
            TrialResult(
                listOf(fact(link, TrialFactStatus.NEEDS_ATTENTION)),
                0u,
                TrialDecision.APPROVE,
            )
        val model = result.toModel()
        val subject = FactSubject.ContactLink(FactSubject.ContactLink.Origin.Introduced)
        assertFalse(subject.verifiedInPerson)
        assertEquals(ResultFact(subject, FactStatus.NeedsAttention), model.facts.single())
        assertEquals(0, model.headline)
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
            ResultFact(
                FactSubject.Meaning(RequestKind.ContactCheck, Decision.Approve),
                FactStatus.NeedsAttention,
            ),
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

    @Test
    fun theOfferUsesTheFirstNameThatTheCoreAcceptsOrTheFallback() {
        val accepts = { name: String -> name.trim().takeIf { it.isNotEmpty() && '\u0007' !in it } }

        assertEquals(
            "Pixel",
            offerDeviceName(listOf(" ", "Bad\u0007", " Pixel ", "Model"), accepts),
        )
        assertEquals(FALLBACK_DEVICE_NAME, offerDeviceName(listOf(" ", "Bad\u0007"), accepts))
        assertEquals(FALLBACK_DEVICE_NAME, offerDeviceName(emptyList(), accepts))
    }

    @Test
    fun qrProgressCopiesEachValue() {
        val read = QR_READ
        val total = QR_TOTAL
        assertEquals(
            QrProgress(read, total, false),
            TrialQrProgress(read.toUInt(), total.toUInt(), false).toModel(),
        )
        assertEquals(
            QrProgress(total, total, true),
            TrialQrProgress(total.toUInt(), total.toUInt(), true).toModel(),
        )
    }

    @Test
    fun eachQrKindMapsToItsTrialKind() {
        assertEquals(TrialQrKind.OFFER, QrKind.Offer.toTrial())
        assertEquals(TrialQrKind.CONFIRMATION, QrKind.Confirmation.toTrial())
        assertEquals(TrialQrKind.CAPSULE, QrKind.Capsule.toTrial())
        assertEquals(TrialQrKind.REPLY, QrKind.Reply.toTrial())
        assertEquals(TrialQrKind.EMERGENCY, QrKind.Emergency.toTrial())
        assertEquals(QrKind.entries.size, TrialQrKind.entries.size)
    }

    private fun fact(subject: TrialFactSubject, status: TrialFactStatus): TrialResultFact =
        TrialResultFact(subject, status)

    private fun trialReview() =
        TrialReview(
            historyRef = id,
            operationId = id,
            requesterFingerprint = "A1B2 C3D4",
            requesterDevice = "Phone",
            requesterTrust = TrialTrustState.CHANGE_PENDING,
            terms = TrialReviewTerms.ContactCheck,
            freshness = TrialFreshnessProfile.DEFERRED,
            expiresAt = DEADLINE,
            keyData = TrialKeyDataStatus.NOT_CURRENT,
            permittedDecisions = listOf(TrialDecision.APPROVE, TrialDecision.DECLINE),
            authorizationPrompts = 2u,
            firstApprovalCommitted = true,
            trustedConfirmationRequired = false,
            biometricKey = TrialBiometricKey.NOT_USED,
        )
}

private const val OPERATION_ID_SIZE = 32
private const val DELAY = 90L
private const val QR_READ = 3
private const val QR_TOTAL = 17
private val DEADLINE: Instant = Instant.ofEpochSecond(1_000L)
