// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.StatusContent
import dev.po4yka.pact.core.designsystem.StatusRole
import dev.po4yka.pact.core.designsystem.StatusSymbol
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.FactStatus
import dev.po4yka.pact.core.ffi.FactSubject
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.KeyData
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.ResultFact

/**
 * The status view of one fact of a result (docs/DESIGN.md §4, §5.3).
 *
 * The role follows the status that the Rust core gives: confirmed is `verified`, a fact that needs
 * attention is `attention`, a failed check is `rejected`, and a fact that Rust did not check is
 * `neutral`. A declined decision and an opinion are `neutral` even when they are confirmed, because
 * they are not a positive result. The view takes no decision of its own. A fact about the signing
 * key is only a statement: Pact checked which key signed, not how the other phone protects it.
 */
@Composable
@ReadOnlyComposable
internal fun ResultFact.content(terms: RequestTerms? = null): StatusContent {
    if (status == FactStatus.NotChecked) {
        return StatusContent(
            StatusRole.Neutral,
            StatusSymbol.Help,
            stringResource(R.string.fact_not_checked),
            stringResource(subject.name),
        )
    }
    val role =
        when (status) {
            FactStatus.Failed -> StatusRole.Rejected
            FactStatus.NeedsAttention -> StatusRole.Attention
            FactStatus.Stated -> StatusRole.Neutral
            else ->
                if ((subject as? FactSubject.Meaning)?.weighsAsNeutral == true) {
                    StatusRole.Neutral
                } else {
                    StatusRole.Verified
                }
        }
    val symbol =
        when (role) {
            StatusRole.Rejected -> StatusSymbol.Block
            StatusRole.Attention -> StatusSymbol.Warning
            else -> subject.symbol
        }
    return StatusContent(role, symbol, label(terms))
}

/** A decline and an opinion must not look like a success. */
private val FactSubject.Meaning.weighsAsNeutral: Boolean
    get() = decision == Decision.Decline || kind == RequestKind.PaymentOpinion

private val FactSubject.Authorization.label: Int
    get() = if (biometric) R.string.fact_signed_biometric else R.string.fact_biometric_not_used

@Composable
@ReadOnlyComposable
private fun ResultFact.label(terms: RequestTerms?): String {
    val failed = status == FactStatus.Failed
    return when (val subject = subject) {
        is FactSubject.ContactLink ->
            stringResource(
                when {
                    subject.origin == FactSubject.ContactLink.Origin.Introduced ->
                        R.string.fact_link_introduced
                    subject.verifiedInPerson && !failed -> R.string.fact_link_verified
                    else -> R.string.fact_link_not_verified
                },
            )
        FactSubject.ResponseOwner ->
            stringResource(
                if (failed) R.string.fact_owner_failed else R.string.fact_owner_confirmed,
            )
        is FactSubject.Meaning -> meaningLabel(subject, failed, terms)
        is FactSubject.Fresh -> freshLabel(subject, status)
        is FactSubject.Keys ->
            stringResource(
                when {
                    failed -> R.string.fact_keys_failed
                    subject.status == KeyData.Current && status == FactStatus.Confirmed ->
                        R.string.fact_keys_current
                    else -> R.string.fact_fresh_check
                },
            )
        FactSubject.TrustedDisplay ->
            stringResource(
                if (status == FactStatus.Confirmed) R.string.fact_display
                else R.string.fact_display_failed,
            )
        is FactSubject.Authorization -> stringResource(subject.label)
    }
}

@Composable
@ReadOnlyComposable
private fun meaningLabel(
    subject: FactSubject.Meaning,
    failed: Boolean,
    terms: RequestTerms?,
): String =
    stringResource(
        when {
            failed || subject.decision == null -> R.string.fact_meaning_unknown
            subject.decision == Decision.Decline ->
                if (subject.kind == RequestKind.PaymentOpinion) R.string.history_advised_against
                else R.string.fact_meaning_declined
            else ->
                when (subject.kind) {
                    RequestKind.ContactCheck -> R.string.fact_meaning_check
                    RequestKind.ClaimConfirmation -> R.string.fact_meaning_claim
                    RequestKind.ActionApproval -> R.string.consent_family_result
                    RequestKind.DeviceAdmission -> R.string.consent_admit_result
                    RequestKind.DeviceRevocation -> R.string.consent_revoke_result
                    RequestKind.DetailsConfirmation -> terms.detailsResult
                    RequestKind.PaymentOpinion -> R.string.opinion_result
                }
        },
    )

@Composable
@ReadOnlyComposable
private fun freshLabel(subject: FactSubject.Fresh, status: FactStatus): String {
    val delay = subject.delaySeconds
    return when {
        status == FactStatus.Failed -> stringResource(R.string.fact_fresh_failed)
        subject.profile == Freshness.Deferred && delay != null ->
            stringResource(R.string.fact_fresh_delay, delayText(delay))
        status == FactStatus.NeedsAttention -> stringResource(R.string.fact_fresh_check)
        else -> stringResource(R.string.fact_fresh_current)
    }
}

private val FactSubject.name: Int
    get() =
        when (this) {
            is FactSubject.ContactLink -> R.string.subject_contact_link
            FactSubject.ResponseOwner -> R.string.subject_owner
            is FactSubject.Meaning -> R.string.subject_meaning
            is FactSubject.Fresh -> R.string.subject_fresh
            is FactSubject.Keys -> R.string.subject_keys
            FactSubject.TrustedDisplay -> R.string.subject_display
            is FactSubject.Authorization -> R.string.fact_authorization
        }

private val FactSubject.symbol: StatusSymbol
    get() =
        when (this) {
            is FactSubject.ContactLink -> StatusSymbol.HowToReg
            FactSubject.ResponseOwner -> StatusSymbol.Smartphone
            is FactSubject.Meaning -> StatusSymbol.Description
            is FactSubject.Fresh -> StatusSymbol.Schedule
            is FactSubject.Keys -> StatusSymbol.History
            FactSubject.TrustedDisplay -> StatusSymbol.Verified
            is FactSubject.Authorization -> StatusSymbol.Smartphone
        }
