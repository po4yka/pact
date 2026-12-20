// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.ApprovalResult as FfiApprovalResult
import dev.po4yka.pact.core.ffi.generated.ContactLink as FfiContactLink
import dev.po4yka.pact.core.ffi.generated.Decision as FfiDecision
import dev.po4yka.pact.core.ffi.generated.FactStatus as FfiFactStatus
import dev.po4yka.pact.core.ffi.generated.FactSubject as FfiFactSubject
import dev.po4yka.pact.core.ffi.generated.FreshnessProfile as FfiFreshness
import dev.po4yka.pact.core.ffi.generated.IntentKind as FfiIntentKind
import dev.po4yka.pact.core.ffi.generated.KeyDataStatus as FfiKeyData
import dev.po4yka.pact.core.ffi.generated.PaymentClaim as FfiPaymentClaim
import dev.po4yka.pact.core.ffi.generated.PaymentDetails as FfiPaymentDetails
import dev.po4yka.pact.core.ffi.generated.PaymentField as FfiPaymentField
import dev.po4yka.pact.core.ffi.generated.PreparedApproval as FfiPreparedApproval
import dev.po4yka.pact.core.ffi.generated.PreparedOperationId as FfiOperationId
import dev.po4yka.pact.core.ffi.generated.ResultFact as FfiResultFact
import dev.po4yka.pact.core.ffi.generated.ReviewTerms as FfiReviewTerms
import dev.po4yka.pact.core.ffi.generated.TrustState as FfiTrustState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ApprovalMappingTest {
    private val id = ByteArray(32) { it.toByte() }
    private val claim =
        FfiPaymentClaim(
            amount = "25 000.00 GEL",
            currencyCode = "GEL",
            payeeName = "Boris Ivanov",
            paymentDetails = FfiPaymentDetails.BankAccount("GE29 NB00 0000 0101 9049 17"),
            purpose = "Rent",
        )

    @Test
    fun aDraftErrorPointsToTheFieldRejectedByTheCore() {
        assertEquals(PaymentField.Amount, FfiPaymentField.AMOUNT.toModel())
        assertEquals(PaymentField.Currency, FfiPaymentField.CURRENCY.toModel())
        assertEquals(PaymentField.Beneficiary, FfiPaymentField.BENEFICIARY.toModel())
        assertEquals(PaymentField.Account, FfiPaymentField.ACCOUNT.toModel())
        assertEquals(PaymentField.Purpose, FfiPaymentField.PURPOSE.toModel())
    }

    @Test
    fun theReviewModelKeepsEachValueOfTheCore() {
        val record =
            FfiPreparedApproval(
                operationId = FfiOperationId(id),
                requester = "Anna",
                requesterDevice = "Anna phone",
                requesterTrust = FfiTrustState.VERIFIED,
                terms = FfiReviewTerms.ClaimConfirmation(claim),
                freshness = FfiFreshness.DEFERRED,
                expiresAt = Instant.parse("2026-12-17T10:00:00Z"),
                keyData = FfiKeyData.NOT_CURRENT,
                permittedDecisions = listOf(FfiDecision.DECLINE, FfiDecision.APPROVE),
                authorizationPrompts = 2u,
                firstApprovalCommitted = true,
                trustedConfirmationRequired = false,
            )
        val model = record.toModel()
        assertEquals(OperationId(id), model.operationId)
        assertEquals("Anna", model.requester)
        assertEquals("Anna phone", model.requesterDevice)
        assertEquals(TrustState.Verified, model.requesterTrust)
        assertEquals(
            RequestTerms.ClaimConfirmation(
                "25 000.00 GEL",
                "GEL",
                "Boris Ivanov",
                "GE29 NB00 0000 0101 9049 17",
                "Rent",
            ),
            model.terms,
        )
        assertEquals(Freshness.Deferred, model.freshness)
        assertEquals(KeyData.NotCurrent, model.keyData)
        assertEquals(listOf(Decision.Decline, Decision.Approve), model.permittedDecisions)
        assertEquals(2, model.authorizationPrompts)
        assertEquals(true, model.firstApprovalCommitted)
        assertFalse(model.toString().contains("Anna"))
        assertFalse(model.toString().contains("Verified"))
        assertFalse(model.terms.toString().contains("GEL"))
    }

    @Test
    fun eachTrustStateOfTheCoreHasItsOwnModelValue() {
        val mapped =
            FfiTrustState.entries.map { state ->
                FfiPreparedApproval(
                        operationId = FfiOperationId(id),
                        requester = "Anna",
                        requesterDevice = "Anna phone",
                        requesterTrust = state,
                        terms = FfiReviewTerms.ContactCheck,
                        freshness = FfiFreshness.INTERACTIVE,
                        expiresAt = Instant.parse("2026-12-17T10:00:00Z"),
                        keyData = FfiKeyData.CURRENT,
                        permittedDecisions = listOf(FfiDecision.DECLINE),
                        authorizationPrompts = 1u,
                        firstApprovalCommitted = false,
                        trustedConfirmationRequired = false,
                    )
                    .toModel()
                    .requesterTrust
            }
        assertEquals(TrustState.entries - TrustState.Introduced - TrustState.Remote, mapped)
    }

    @Test
    fun theResultKeepsTheOrderTheStatusAndTheHeadlineOfTheCore() {
        val record =
            FfiApprovalResult(
                facts =
                    listOf(
                        FfiResultFact(
                            FfiFactSubject.ContactLink(FfiContactLink.NOT_VERIFIED),
                            FfiFactStatus.NEEDS_ATTENTION,
                        ),
                        FfiResultFact(FfiFactSubject.ResponseOwner, FfiFactStatus.CONFIRMED),
                        FfiResultFact(
                            FfiFactSubject.Meaning(
                                FfiIntentKind.CONTACT_CHECK,
                                FfiDecision.APPROVE,
                            ),
                            FfiFactStatus.CONFIRMED,
                        ),
                        FfiResultFact(
                            FfiFactSubject.Freshness(FfiFreshness.DEFERRED, 3600uL),
                            FfiFactStatus.CONFIRMED,
                        ),
                        FfiResultFact(
                            FfiFactSubject.KeyData(FfiKeyData.CURRENT),
                            FfiFactStatus.FAILED,
                        ),
                        FfiResultFact(FfiFactSubject.TrustedDisplay, FfiFactStatus.NOT_CHECKED),
                    ),
                headline = 4u,
                decision = FfiDecision.APPROVE,
            )
        assertEquals(EXPECTED_RESULT, record.toModel())
    }
}

private val EXPECTED_RESULT =
    ResponseResult(
        facts =
            kotlinx.collections.immutable.persistentListOf(
                ResultFact(FactSubject.ContactLink(false), FactStatus.NeedsAttention),
                ResultFact(FactSubject.ResponseOwner, FactStatus.Confirmed),
                ResultFact(
                    FactSubject.Meaning(RequestKind.ContactCheck, Decision.Approve),
                    FactStatus.Confirmed,
                ),
                ResultFact(
                    FactSubject.Fresh(Freshness.Deferred, 3600L),
                    FactStatus.Confirmed,
                ),
                ResultFact(FactSubject.Keys(KeyData.Current), FactStatus.Failed),
                ResultFact(FactSubject.TrustedDisplay, FactStatus.NotChecked),
            ),
        headline = 4,
        decision = Decision.Approve,
    )
