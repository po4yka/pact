// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.DeviceRotation
import dev.po4yka.pact.core.ffi.RotationPhase
import dev.po4yka.pact.core.ffi.SavedContact

@Composable
internal fun RotationActions(
    book: ContactBook,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    output: (DeviceDocument) -> Unit,
) {
    if (book.devices.isEmpty()) return
    var opened by remember(book) { mutableStateOf(false) }
    var selected by remember(book) { mutableStateOf<SavedContact?>(null) }
    var step by remember(book) { mutableStateOf<DeviceRotation?>(null) }
    TransferButton(R.string.rotation_title) { opened = !opened }
    if (!opened) return
    book.devices.forEach { contact ->
        TextButton(
            onClick = {
                selected = null
                step = null
                operation.run(R.string.rotation_failure) {
                    step = devices.currentRotation(contact)
                    selected = contact
                }
            },
            modifier = Modifier.sensitiveData(),
        ) {
            Text(contact.label, Modifier.sensitiveData())
        }
    }
    val contact = selected
    val display = step
    if (contact != null && display != null) {
        key(contact, display) {
            RotationStep(contact, display, output) {
                step = null
                operation.run(R.string.rotation_failure) { step = devices.startRotation(contact) }
            }
            OpenDeviceDocument(
                R.string.rotation_open,
                contact.label + "\n" + stringResource(R.string.rotation_open_note),
                operation,
                failure = R.string.rotation_failure,
            ) { packet ->
                step = null
                step = devices.advanceRotation(contact, packet)
            }
        }
    }
}

@Composable
internal fun RotationStep(
    contact: SavedContact,
    step: DeviceRotation,
    output: (DeviceDocument) -> Unit,
    start: () -> Unit,
) {
    var confirm by remember(contact, step) { mutableStateOf(false) }
    val instructions =
        when (step.phase) {
            RotationPhase.Idle -> R.string.rotation_idle
            RotationPhase.Offer -> R.string.rotation_offer
            RotationPhase.Challenge ->
                if (step.packet.isEmpty()) R.string.rotation_retry else R.string.rotation_challenge
            RotationPhase.Proof -> R.string.rotation_proof
            RotationPhase.Complete -> R.string.rotation_complete
        }
    Text(stringResource(instructions))
    Text(contact.label, Modifier.sensitiveData())
    if (step.packet.isNotEmpty()) {
        TransferButton(R.string.rotation_deliver) {
            output(DeviceDocument(instructions, step.packet, contact.label))
        }
    }
    if (step.phase != RotationPhase.Offer && step.phase != RotationPhase.Challenge) {
        TransferButton(R.string.rotation_start) { confirm = true }
    }
    if (confirm) {
        TransferConfirm(
            contact.label + "\n" + stringResource(R.string.rotation_start_note),
            {
                confirm = false
                start()
            },
            { confirm = false },
        )
    }
}
