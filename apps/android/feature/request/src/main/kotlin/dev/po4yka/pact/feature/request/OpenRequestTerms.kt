// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.TermsRow
import dev.po4yka.pact.core.designsystem.TermsValueStyle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.designsystem.textLocale
import dev.po4yka.pact.core.ffi.ContactDetail
import dev.po4yka.pact.core.ffi.RequestTerms

@get:StringRes
internal val ContactDetail.label: Int
    get() =
        when (this) {
            is ContactDetail.PhoneNumber -> R.string.details_phone
            is ContactDetail.BankAccount -> R.string.details_account
        }

@get:StringRes
internal val ContactDetail.question: Int
    get() =
        when (this) {
            is ContactDetail.PhoneNumber -> R.string.details_question_phone
            is ContactDetail.BankAccount -> R.string.details_question_account
        }

@get:StringRes
internal val ContactDetail.approveLabel: Int
    get() =
        when (this) {
            is ContactDetail.PhoneNumber -> R.string.details_approve_phone
            is ContactDetail.BankAccount -> R.string.details_approve_account
        }

/** What an approval shows. Without the terms, the text does not say which of the two it was. */
@get:StringRes
internal val RequestTerms?.detailsResult: Int
    get() =
        when ((this as? RequestTerms.DetailsConfirmation)?.detail) {
            is ContactDetail.PhoneNumber -> R.string.details_result_phone
            is ContactDetail.BankAccount -> R.string.details_result_account
            null -> R.string.details_result
        }

/** The rows of new details and of a payment that needs an opinion. */
internal fun LazyListScope.openTerms(terms: RequestTerms) {
    when (terms) {
        is RequestTerms.DetailsConfirmation ->
            item {
                TermsRow(
                    stringResource(terms.detail.label),
                    terms.detail.value,
                    style = TermsValueStyle.TabularFigures,
                )
            }
        is RequestTerms.PaymentOpinion -> {
            claimTerms(terms.payment)
            item {
                TermsRow(stringResource(R.string.opinion_requester), terms.claimedRequester)
            }
        }
        else -> Unit
    }
}

/** The confirmation of new details or of an opinion. It says what the approval means. */
@Composable
internal fun OpenConfirmationTerms(terms: RequestTerms) {
    when (terms) {
        is RequestTerms.DetailsConfirmation -> {
            val detail = terms.detail
            DialogTerm(stringResource(detail.label), detail.value)
            Text(
                stringResource(
                    when (detail) {
                        is ContactDetail.PhoneNumber -> R.string.details_confirm_phone
                        is ContactDetail.BankAccount -> R.string.details_confirm_account
                    },
                ),
                Modifier.sensitiveData(),
            )
        }
        is RequestTerms.PaymentOpinion -> {
            Text(stringResource(R.string.opinion_confirm), Modifier.sensitiveData())
            val claim = terms.payment
            DialogTerm(
                stringResource(R.string.terms_amount),
                claim.amount,
                amount = true,
                spokenValue = spokenAmount(claim.amount, claim.currencyCode, textLocale()),
            )
            DialogTerm(stringResource(R.string.terms_payee), claim.payeeName)
            DialogTerm(stringResource(R.string.terms_account), claim.account)
            DialogTerm(stringResource(R.string.terms_purpose), claim.purpose)
            DialogTerm(stringResource(R.string.opinion_requester), terms.claimedRequester)
        }
        else -> Unit
    }
}
