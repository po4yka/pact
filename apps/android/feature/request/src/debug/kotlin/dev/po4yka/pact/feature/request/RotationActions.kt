// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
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
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.DeviceGeneration
import dev.po4yka.pact.core.ffi.DeviceRotation
import dev.po4yka.pact.core.ffi.RotationPhase
import dev.po4yka.pact.core.ffi.SavedContact

@Composable
internal fun RotationActions(
    book: ContactBook,
    devices: DeviceEnrollment,
    operation: DirectoryOperation,
    resume: SavedContact? = null,
    output: (DeviceDocument) -> Unit,
) {
    var generation by remember(book) { mutableStateOf<DeviceGeneration?>(null) }
    var selected by remember(book) { mutableStateOf<SavedContact?>(null) }
    var step by remember(book) { mutableStateOf<DeviceRotation?>(null) }
    TransferButton(R.string.rotation_title) {
        step = null
        selected = null
        if (generation != null) generation = null
        else
            operation.run(R.string.rotation_failure) {
                val keys = devices.deviceRotation()
                if (resume != null) {
                    step = devices.currentRotation(resume)
                    selected = resume
                }
                generation = keys
            }
    }
    val keys = generation ?: return
    fun close() {
        generation = null
        operation.refreshOnClose()
    }
    DeviceTask(R.string.rotation_title, ::close) {
        if (resume == null) {
            GenerationControls(keys.generation, keys.count, keys.overlap) { emergency ->
                operation.run(R.string.rotation_failure) {
                    step = null
                    generation = devices.startDeviceRotation(emergency)
                }
            }
            RotationTargets(book, keys) { contact ->
                step = null
                operation.run(R.string.rotation_failure) {
                    step = devices.currentRotation(contact)
                    selected = contact
                }
            }
        }
        val contact = selected
        val display = step
        if (contact == null || display == null) return@DeviceTask
        key(contact, display) {
            RotationStep(
                contact,
                display,
                output,
                keys.generation == 1uL || keys.needsOffer(contact),
            ) {
                step = null
                operation.run(R.string.rotation_failure) { step = devices.startRotation(contact) }
            }
            OpenRotationDocument(contact, operation) { packet ->
                step = null
                step = devices.advanceRotation(contact, packet)
                generation = devices.deviceRotation()
            }
        }
    }
}

@Composable
private fun OpenRotationDocument(
    contact: SavedContact,
    operation: DirectoryOperation,
    advance: suspend (ByteArray) -> Unit,
) {
    OpenDeviceDocument(
        R.string.rotation_open,
        contact.label + "\n" + stringResource(R.string.rotation_open_note),
        operation,
        failure = R.string.rotation_failure,
        accept = advance,
    )
}

@Composable
private fun RotationTargets(
    book: ContactBook,
    keys: DeviceGeneration,
    choose: (SavedContact) -> Unit,
) {
    book.devices.forEach { contact ->
        TextButton(
            enabled = contact.access != ContactAccess.Paused,
            onClick = { choose(contact) },
            modifier = Modifier.sensitiveData(),
        ) {
            val label =
                if (contact.access == ContactAccess.Paused)
                    contact.label + "\n" + stringResource(R.string.contact_paused)
                else if (keys.needsOffer(contact))
                    stringResource(R.string.generation_pending, contact.label)
                else contact.label
            Text(label, Modifier.sensitiveData())
        }
    }
}

@Composable
internal fun RotationStep(
    contact: SavedContact,
    step: DeviceRotation,
    output: (DeviceDocument) -> Unit,
    allowOffer: Boolean = true,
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
    Column {
        Text(stringResource(instructions))
        Text(contact.label, Modifier.sensitiveData())
        if (step.packet.isNotEmpty()) {
            TransferButton(R.string.rotation_deliver) {
                output(DeviceDocument(instructions, step.packet, contact.label))
            }
        }
        if (allowOffer && !step.pausesRequests) {
            TransferButton(R.string.rotation_start) { confirm = true }
        }
        if (confirm) {
            TrustConfirmation(
                contact.label + "\n" + stringResource(R.string.rotation_start_note),
                R.string.rotation_start,
                contact.deviceId,
                { confirm = false },
            ) {
                confirm = false
                start()
            }
        }
    }
}

@Composable
internal fun GenerationControls(
    generation: ULong,
    pending: Int,
    overlap: Boolean,
    start: (Boolean) -> Unit,
) {
    var choice by remember(generation) { mutableStateOf<Boolean?>(null) }
    Text(
        stringResource(R.string.generation_status, generation.toString(), pending),
        Modifier.sensitiveData(),
    )
    if (overlap) Text(stringResource(R.string.generation_overlap), Modifier.sensitiveData())
    if (pending > 0) Text(stringResource(R.string.generation_steps), Modifier.sensitiveData())
    TransferButton(R.string.generation_start) { choice = false }
    TransferButton(R.string.generation_emergency) { choice = true }
    choice?.let { emergency ->
        val body = if (emergency) R.string.generation_stop else R.string.generation_plan
        TrustConfirmation(
            stringResource(body),
            if (emergency) R.string.generation_confirm else R.string.generation_start,
            null,
            { choice = null },
        ) {
            choice = null
            start(emergency)
        }
    }
}
