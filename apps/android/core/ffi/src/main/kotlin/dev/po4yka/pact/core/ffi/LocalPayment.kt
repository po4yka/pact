// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.PaymentDraft
import dev.po4yka.pact.core.ffi.generated.paymentPreview
import dev.po4yka.pact.core.ffi.generated.releaseApprovalPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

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
                val draft =
                    with(input) { PaymentDraft(amount, currency, beneficiary, account, purpose) }
                paymentPreview(draft).toModel()
            }
        } catch (_: PactCoreException) {
            throw RequestException(RequestFailure.Rejected)
        }
    }
