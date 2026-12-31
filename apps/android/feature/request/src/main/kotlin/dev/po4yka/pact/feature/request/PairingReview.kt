// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PairingKeyNote
import dev.po4yka.pact.core.ffi.PairingPermission
import dev.po4yka.pact.core.ffi.PairingProgress

/**
 * The confirmation before this phone signs. It names the other phone, the contact whose earlier
 * relationship ends, and each permitted request. The phone that started comes here two times: the
 * second time, the other phone is verified.
 */
@Composable
internal fun ColumnScope.ReviewStep(
    progress: PairingProgress,
    notice: PairingNotice?,
    confirm: () -> Unit,
) {
    StepTitle(stringResource(R.string.pairing_confirm_title))
    PairingNoticeText(notice)
    PairingPeerName(progress)
    StepText(stringResource(R.string.pairing_name_question))
    progress.replacedName?.let { PairingEffect(it, progress.blocksReplaced) }
    progress.keyNote?.let { PairingKeyNoteText(it) }
    StepText(stringResource(R.string.pairing_person))
    StepText(stringResource(R.string.pairing_rights))
    progress.permissions.forEach { Permission(it) }
    StepText(stringResource(R.string.pairing_prompts, progress.prompts.toString()))
    Button(confirm, Modifier.fillMaxWidth()) { Text(stringResource(R.string.prompt_pairing)) }
}

/**
 * What this pairing changes for the biometric key of the other phone (ADR-054). A change needs a
 * meeting: a code from a forwarded image can look like one.
 */
@Composable
private fun PairingKeyNoteText(note: PairingKeyNote) {
    val text =
        when (note) {
            PairingKeyNote.Reported -> R.string.contact_reports_biometric_key
            PairingKeyNote.New -> R.string.pairing_new_biometric_key
            PairingKeyNote.Removed -> R.string.pairing_no_biometric_key
        }
    StepText(stringResource(text))
    if (note != PairingKeyNote.Reported) {
        StepText(stringResource(R.string.pairing_side_by_side))
    }
}

@Composable
private fun Permission(permission: PairingPermission) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(
            stringResource(permission.kind.title),
            style = MaterialTheme.typography.titleMedium,
        )
        if (permission.deferred) {
            Text(
                stringResource(R.string.pairing_deferred),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * The name in the offer of the other phone, and whether its keys are checked. Before that, a person
 * between the two phones can change the name.
 */
@Composable
internal fun PairingPeerName(progress: PairingProgress) {
    val name = progress.peerName ?: return
    val text = if (progress.peerVerified) R.string.pairing_name_verified else R.string.pairing_name
    Text(
        stringResource(text, isolated(name)),
        Modifier.sensitiveData(),
        style = MaterialTheme.typography.bodyLarge,
    )
}

/** Why the same step is on the screen again. */
@Composable
internal fun PairingNoticeText(notice: PairingNotice?) {
    val text =
        when (notice) {
            null -> return
            PairingNotice.Code -> R.string.pairing_notice_code
            PairingNotice.Person -> R.string.pairing_notice_person
            PairingNotice.Offer -> R.string.pairing_notice_offer
            PairingNotice.Refused -> R.string.pairing_notice_refused
            PairingNotice.Cancelled -> R.string.failure_cancelled
            PairingNotice.BiometricKeyEnded -> R.string.biometric_key_stopped
            PairingNotice.BiometricKeyUnreadable -> R.string.biometric_key_unreadable
        }
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyLarge,
    )
}
