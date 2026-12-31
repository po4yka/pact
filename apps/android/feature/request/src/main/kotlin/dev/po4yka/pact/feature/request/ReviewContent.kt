// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.ContactHeader
import dev.po4yka.pact.core.designsystem.FactListItem
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.StatusContent
import dev.po4yka.pact.core.designsystem.StatusRole
import dev.po4yka.pact.core.designsystem.StatusSymbol
import dev.po4yka.pact.core.designsystem.TermsRow
import dev.po4yka.pact.core.designsystem.TermsValueStyle
import dev.po4yka.pact.core.designsystem.TrustStatePresentation
import dev.po4yka.pact.core.designsystem.content
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.designsystem.textLocale
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.KeyData
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.TrustState
import java.time.Instant

/**
 * The review screen of docs/DESIGN.md §5.2, in its order: the contact header, the question, the
 * terms, the facts before the decision, the transferability explanation, and the decision bar.
 */
@Composable
internal fun ReviewContent(
    model: ReviewModel,
    now: Instant,
    select: (Decision) -> Unit,
    padding: PaddingValues,
    selectOrdinary: (() -> Unit)? = null,
) {
    val request = model.request
    val deadline = deadlineText(request.freshness, request.expiresAt, now)
    val name =
        model.contact.localAlias
            ?: request.requesterFingerprint?.let { stringResource(R.string.request_origin) }
            ?: request.requester
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
        item {
            ContactHeader(
                localName = name,
                deviceName =
                    request.requesterFingerprint?.let {
                        stringResource(R.string.device_reported) + "\n" + model.contact.deviceName
                    } ?: model.contact.deviceName,
                status = model.contact.trust.presentation(),
            )
        }
        item { Paragraph(question(request)) }
        if (request.terms is RequestTerms.PaymentOpinion) {
            item { Paragraph(stringResource(R.string.opinion_not_permission)) }
        }
        request.requesterFingerprint?.let { id ->
            item {
                TermsRow(
                    stringResource(R.string.device_fingerprint),
                    id,
                    style = TermsValueStyle.Fingerprint,
                )
            }
        }
        terms(request.terms)
        reviewFacts(request, deadline)
        if (Decision.Approve in request.permittedDecisions) {
            item {
                Transferability(
                    model.contact.deviceName,
                    request.firstApprovalCommitted,
                    opinion = request.terms is RequestTerms.PaymentOpinion,
                )
            }
        }
        if (request.authorizationPrompts == TWO_PROMPTS) {
            item { Paragraph(stringResource(R.string.prompts_two)) }
        }
        item { DecisionBar(request, select, Modifier.padding(16.dp), selectOrdinary) }
    }
}

/** The facts that the user reads before the decision. */
private fun LazyListScope.reviewFacts(request: PreparedRequest, deadline: String) {
    item { SectionTitle(stringResource(R.string.review_facts_title)) }
    item { ListItem(modifier = Modifier.sensitiveData()) { Text(deadline, style = tabular()) } }
    item { ListItem { Text(freshnessText(request.freshness)) } }
    if (request.keyData == KeyData.NotCurrent) {
        item { FactListItem(keyDataWarning()) }
    }
}

/** The presentation of the trust state that the core reports. The mapping takes no decision. */
@Composable
@ReadOnlyComposable
private fun TrustState.presentation(): StatusContent =
    when (this) {
        TrustState.Unverified -> TrustStatePresentation.Unverified.content()
        TrustState.Verified -> TrustStatePresentation.Verified.content()
        TrustState.ChangePending -> TrustStatePresentation.ChangePending.content()
        TrustState.Stale -> TrustStatePresentation.Stale.content()
        TrustState.Suspended -> TrustStatePresentation.Suspended.content()
        TrustState.Revoked -> TrustStatePresentation.Revoked.content()
        TrustState.RecoveryPending -> TrustStatePresentation.RecoveryPending.content()
        TrustState.Remote ->
            StatusContent(
                StatusRole.Attention,
                StatusSymbol.Warning,
                stringResource(R.string.remote_contact_check),
            )
        TrustState.Introduced ->
            StatusContent(
                StatusRole.Attention,
                StatusSymbol.Warning,
                stringResource(R.string.fact_link_introduced),
            )
    }

@Composable
@ReadOnlyComposable
private fun question(request: PreparedRequest): String =
    when (val terms = request.terms) {
        is Consent -> stringResource(terms.question())
        RequestTerms.ContactCheck -> stringResource(R.string.review_question_contact_check)
        is RequestTerms.ClaimConfirmation -> stringResource(R.string.review_question_claim)
        is RequestTerms.DetailsConfirmation -> stringResource(terms.detail.question)
        is RequestTerms.PaymentOpinion -> stringResource(R.string.opinion_question)
    }

internal fun LazyListScope.terms(terms: RequestTerms) {
    if (terms is Consent) {
        item { SectionTitle(stringResource(R.string.review_terms_title)) }
        item { ConsentDetails(terms) }
        return
    }
    if (terms === RequestTerms.ContactCheck) return
    item { SectionTitle(stringResource(R.string.review_terms_title)) }
    if (terms is RequestTerms.ClaimConfirmation) claimTerms(terms) else openTerms(terms)
}

internal fun LazyListScope.claimTerms(terms: RequestTerms.ClaimConfirmation) {
    item {
        TermsRow(
            stringResource(R.string.terms_amount),
            terms.amount,
            style = TermsValueStyle.Amount,
            spokenValue = spokenAmount(terms.amount, terms.currencyCode, textLocale()),
        )
    }
    item {
        TermsRow(
            stringResource(R.string.terms_payee),
            terms.payeeName,
            style = TermsValueStyle.Payee,
        )
    }
    item {
        TermsRow(
            stringResource(R.string.terms_account),
            terms.account,
            style = TermsValueStyle.TabularFigures,
        )
    }
    item { TermsRow(stringResource(R.string.terms_purpose), terms.purpose) }
}

@Composable
@ReadOnlyComposable
private fun freshnessText(freshness: Freshness): String =
    when (freshness) {
        Freshness.Interactive -> stringResource(R.string.freshness_interactive)
        Freshness.Deferred -> stringResource(R.string.freshness_deferred)
    }

@Composable
@ReadOnlyComposable
private fun keyDataWarning(): StatusContent =
    StatusContent(
        role = StatusRole.Attention,
        symbol = StatusSymbol.History,
        label = stringResource(R.string.key_data_not_current),
        detail = stringResource(R.string.key_data_not_current_detail),
    )

/**
 * The explanation that a signed approval or opinion is transferable (docs/DESIGN.md §5.2.1): the
 * full text before the first committed approval, then one short line. It has no button of its own.
 */
@Composable
private fun Transferability(name: String, firstApprovalCommitted: Boolean, opinion: Boolean) {
    if (firstApprovalCommitted) {
        val short = if (opinion) R.string.opinion_transfer_short else R.string.transfer_short
        Paragraph(stringResource(short, isolated(name)), Modifier.sensitiveData())
    } else {
        ListItem(
            supportingContent = {
                Text(
                    stringResource(
                        if (opinion) R.string.opinion_transfer_body
                        else R.string.transfer_full_body,
                        isolated(name),
                    ),
                    Modifier.sensitiveData(),
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
        ) {
            Text(
                stringResource(
                    if (opinion) R.string.opinion_transfer_title else R.string.transfer_full_title,
                    isolated(name),
                ),
                Modifier.semantics { heading() }.sensitiveData(),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
internal fun Paragraph(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
@ReadOnlyComposable
internal fun tabular() =
    MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = TABULAR_FIGURES)

internal const val TABULAR_FIGURES: String = "tnum"
