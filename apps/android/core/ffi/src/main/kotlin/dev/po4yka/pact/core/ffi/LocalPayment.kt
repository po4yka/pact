// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.PaymentDraft
import dev.po4yka.pact.core.ffi.generated.PaymentField as CorePaymentField
import dev.po4yka.pact.core.ffi.generated.invalidPaymentField as checkField
import dev.po4yka.pact.core.ffi.generated.paymentPreview
import dev.po4yka.pact.core.ffi.generated.releaseApprovalPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** A field that fails the local Rust payment check. */
public enum class PaymentField {
    Amount,
    Currency,
    Beneficiary,
    Account,
    Purpose,
}

private fun PaymentInput.draft(): PaymentDraft =
    PaymentDraft(amount, currency, beneficiary, account, purpose)

internal fun CorePaymentField.toModel(): PaymentField =
    when (this) {
        CorePaymentField.AMOUNT -> PaymentField.Amount
        CorePaymentField.CURRENCY -> PaymentField.Currency
        CorePaymentField.BENEFICIARY -> PaymentField.Beneficiary
        CorePaymentField.ACCOUNT -> PaymentField.Account
        CorePaymentField.PURPOSE -> PaymentField.Purpose
    }

/** Identifies an invalid field without returning the rejected input. */
public suspend fun invalidPaymentField(
    dispatcher: CoroutineDispatcher,
    input: PaymentInput,
): PaymentField? =
    withContext(dispatcher) {
        try {
            callCore { checkField(input.draft()) }?.toModel()
        } catch (_: PactCoreException) {
            throw RequestException(RequestFailure.Unavailable)
        }
    }

/** The release path validates local drafts only. A change to the policy requires a new adapter. */
public suspend fun localPaymentPreview(
    dispatcher: CoroutineDispatcher,
    input: PaymentInput,
): RequestTerms.ClaimConfirmation =
    withContext(dispatcher) {
        try {
            callCore {
                val policy = releaseApprovalPolicy()
                if (policy.canExchange || policy.blockingProfiles.isEmpty()) {
                    throw RequestException(RequestFailure.Unavailable)
                }
                paymentPreview(input.draft()).toModel()
            }
        } catch (_: PactCoreException) {
            throw RequestException(RequestFailure.Rejected)
        }
    }
