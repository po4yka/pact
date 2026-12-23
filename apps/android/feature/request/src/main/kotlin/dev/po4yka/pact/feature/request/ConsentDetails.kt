// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.TermsRow
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.FamilyTask

internal fun Consent.question() =
    when (this) {
        is Consent.Family ->
            when (task) {
                FamilyTask.CollectChild -> R.string.consent_collect_question
                FamilyTask.HandOverKeys -> R.string.consent_keys_question
            }
        is Consent.Device ->
            when (change) {
                DeviceChange.Admission -> R.string.consent_admit_question
                DeviceChange.Revocation -> R.string.consent_revoke_question
            }
    }

internal fun Consent.approvalLabel() =
    when (this) {
        is Consent.Family ->
            when (task) {
                FamilyTask.CollectChild -> R.string.consent_collect_approve
                FamilyTask.HandOverKeys -> R.string.consent_keys_approve
            }
        is Consent.Device ->
            when (change) {
                DeviceChange.Admission -> R.string.consent_admit_approve
                DeviceChange.Revocation -> R.string.consent_revoke_approve
            }
    }

internal fun FamilyTask.subjectLabel() =
    when (this) {
        FamilyTask.CollectChild -> R.string.consent_child
        FamilyTask.HandOverKeys -> R.string.consent_recipient
    }

internal fun FamilyTask.label() =
    when (this) {
        FamilyTask.CollectChild -> R.string.consent_collect
        FamilyTask.HandOverKeys -> R.string.consent_keys
    }

internal fun DeviceChange.label() =
    when (this) {
        DeviceChange.Admission -> R.string.consent_admit
        DeviceChange.Revocation -> R.string.consent_revoke
    }

@Composable
internal fun ConsentDetails(terms: Consent, dialog: Boolean = false) {
    val row: @Composable (Int, String) -> Unit = { label, value ->
        if (dialog) DialogTerm(stringResource(label), value)
        else TermsRow(stringResource(label), value)
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (dialog) 12.dp else 0.dp)) {
        when (terms) {
            is Consent.Family -> {
                row(R.string.consent_action, stringResource(terms.task.label()))
                row(terms.task.subjectLabel(), terms.subject)
                row(R.string.consent_place, terms.place)
                localTimeText(terms.atUtc)?.let { row(R.string.consent_at_local, it) }
                row(R.string.consent_at, terms.atUtc)
            }
            is Consent.Device -> {
                row(R.string.consent_action, stringResource(terms.change.label()))
                row(R.string.consent_device, terms.deviceId)
                row(R.string.consent_bundle, terms.bundleHash)
                val note = stringResource(R.string.consent_no_change)
                if (dialog) Text(note) else Paragraph(note)
            }
        }
    }
}
