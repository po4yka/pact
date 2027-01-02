// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.isolated
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactIntroduction
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.SavedContact

private const val CONSENT_REQUEST = 1
private const val CONTACT_CONSENT = 2
private const val CONTACT_DISCLOSURE = 3
private const val DEVICE_OFFER = 4
private const val FORWARDED_OFFER = 5
private const val DIRECT_CHALLENGE = 6
private const val DIRECT_PROOF = 7
private const val FINAL_ACKNOWLEDGEMENT = 8
private const val INTRODUCTION_COMPLETE = 9

private class ReviewedIntroduction(val summary: ContactIntroduction, val bytes: ByteArray)

internal fun introductionQuestion(step: Int): Int? =
    when (step) {
        CONSENT_REQUEST -> R.string.intro_consent
        CONTACT_CONSENT -> R.string.intro_disclose
        CONTACT_DISCLOSURE -> R.string.intro_offer
        DEVICE_OFFER -> R.string.intro_forward
        FORWARDED_OFFER -> R.string.intro_challenge
        DIRECT_CHALLENGE -> R.string.intro_answer
        DIRECT_PROOF,
        FINAL_ACKNOWLEDGEMENT -> R.string.intro_finish
        else -> null
    }

internal fun introductionDestination(step: Int): Int? =
    when (step) {
        CONSENT_REQUEST,
        FORWARDED_OFFER,
        DIRECT_PROOF -> R.string.intro_to_contact
        CONTACT_CONSENT,
        DEVICE_OFFER -> R.string.intro_to_primary
        CONTACT_DISCLOSURE,
        DIRECT_CHALLENGE -> R.string.intro_to_link
        FINAL_ACKNOWLEDGEMENT -> R.string.intro_last
        else -> null
    }

internal fun ContactIntroduction.document(): DeviceDocument? {
    val message = introductionDestination(step)
    if (message == null || packet.isEmpty()) return null
    return DeviceDocument(message, packet, "${isolated(peerName)} · $peerId")
}

@Composable
internal fun IntroductionActions(
    book: ContactBook,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    output: (DeviceDocument) -> Unit,
    row: @Composable (Int, () -> Unit) -> Unit = { label, open -> TransferButton(label, open) },
) {
    var expanded by retain { mutableStateOf(false) }
    row(R.string.intro_title) { expanded = !expanded }
    fun close() {
        expanded = false
        operation.refreshOnClose()
    }
    if (expanded)
        DeviceTask(R.string.intro_title, ::close) {
            IntroductionContent(book, devices, operation, output, ::close)
        }
}

@Composable
private fun IntroductionContent(
    book: ContactBook,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    output: (DeviceDocument) -> Unit,
    close: () -> Unit,
) {
    Text(stringResource(R.string.intro_guide))
    val selected = book.selected
    val deliver: (ContactIntroduction?) -> Unit = { value ->
        val document = value?.document()
        when {
            value == null -> operation.notice = R.string.intro_empty
            value.step == INTRODUCTION_COMPLETE && value.packet.isEmpty() ->
                operation.notice = R.string.intro_done
            document == null -> operation.notice = R.string.intro_error
            else -> output(document)
        }
    }
    if (selected != null) {
        Text(selected.label, Modifier.sensitiveData())
        AskContact(book, selected, devices, operation, deliver)
        ReadIntroduction(selected, devices, operation, deliver)
    } else Text(stringResource(R.string.device_select))
    TransferButton(R.string.intro_resume) {
        operation.run(R.string.intro_error) { deliver(devices.currentIntroduction()) }
    }
    var ending by remember { mutableStateOf(false) }
    TransferButton(R.string.intro_stop) { ending = true }
    if (ending)
        TransferConfirm(
            R.string.intro_stop,
            stringResource(R.string.intro_discard),
            {
                ending = false
                operation.run(R.string.intro_error) {
                    devices.cancelIntroduction()
                    close()
                }
            },
            { ending = false },
        )
}

@Composable
private fun AskContact(
    book: ContactBook,
    selected: SavedContact,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    deliver: (ContactIntroduction) -> Unit,
) {
    if (book.devices.size < 2) return
    var choosing by remember { mutableStateOf(false) }
    var pending by remember(book) { mutableStateOf<SavedContact?>(null) }
    TransferButton(R.string.intro_choose) { choosing = !choosing }
    if (choosing) {
        book.devices
            .filter { it.deviceId != selected.deviceId }
            .forEach { recipient ->
                TextButton({ pending = recipient }, Modifier.sensitiveData()) {
                    Text(recipient.label, Modifier.sensitiveData())
                }
            }
    }
    pending?.let { contact ->
        IntroductionConfirmation(
            R.string.intro_start,
            selected.label,
            contact.label,
            { pending = null },
        ) {
            pending = null
            choosing = false
            operation.run(R.string.intro_error) {
                deliver(devices.introduceContact(selected, contact))
            }
        }
    }
}

@Composable
private fun ReadIntroduction(
    selected: SavedContact,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    deliver: (ContactIntroduction) -> Unit,
) {
    var pending by remember(selected) { mutableStateOf<ReviewedIntroduction?>(null) }
    OpenDeviceDocument(
        R.string.intro_open,
        R.string.confirm_check_file,
        stringResource(R.string.intro_check),
        operation,
        failure = R.string.intro_error,
    ) { bytes ->
        val preview = devices.previewIntroduction(selected, bytes)
        if (introductionQuestion(preview.step) == null) operation.notice = R.string.intro_error
        else pending = ReviewedIntroduction(preview, bytes)
    }
    pending?.let { reviewed ->
        val preview = reviewed.summary
        IntroductionConfirmation(
            introductionQuestion(preview.step) ?: return@let,
            selected.label,
            "${isolated(preview.peerName)} · ${preview.peerId}",
            { pending = null },
        ) {
            pending = null
            operation.run(R.string.intro_error) {
                deliver(devices.advanceIntroduction(selected, reviewed.bytes))
            }
        }
    }
}

internal fun introductionAction(question: Int): Int =
    when (question) {
        R.string.intro_start -> R.string.intro_action_start
        R.string.intro_consent -> R.string.intro_action_consent
        R.string.intro_disclose -> R.string.intro_action_disclose
        R.string.intro_offer -> R.string.intro_action_offer
        R.string.intro_forward -> R.string.intro_action_forward
        R.string.intro_challenge -> R.string.intro_action_challenge
        R.string.intro_answer -> R.string.intro_action_answer
        R.string.intro_finish -> R.string.intro_action_finish
        else -> error("Unexpected introduction question")
    }

@Composable
internal fun IntroductionConfirmation(
    question: Int,
    selected: String,
    peer: String,
    cancel: () -> Unit,
    accept: () -> Unit,
) {
    PaneAlertDialog(
        onDismissRequest = cancel,
        title = { Text(stringResource(R.string.intro_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(question))
                Text(selected, Modifier.sensitiveData())
                Text(peer, Modifier.sensitiveData())
            }
        },
        confirmButton = {
            ProtectWindow()
            TransferButton(introductionAction(question), accept)
        },
        dismissButton = { TransferButton(R.string.confirm_cancel, cancel) },
    )
}
