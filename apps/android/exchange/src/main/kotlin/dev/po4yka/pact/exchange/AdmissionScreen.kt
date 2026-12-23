// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import uniffi.approval_exchange.AdmissionAction
import uniffi.approval_exchange.AdmissionRole
import uniffi.approval_exchange.AdmissionStep
import uniffi.approval_exchange.AdmissionView

private val AdmissionRole.label: Int
    get() =
        when (this) {
            AdmissionRole.BROKER -> R.string.admission_broker
            AdmissionRole.DEVICE -> R.string.admission_device
            AdmissionRole.CONTACT -> R.string.admission_contact
        }

private val AdmissionAction.label: Int
    get() =
        when (this) {
            AdmissionAction.READ_CARD -> R.string.admission_read_card
            AdmissionAction.CONFIRM_PEER -> R.string.admission_confirm_peer
            AdmissionAction.READ_SETUP -> R.string.admission_read_setup
            AdmissionAction.CONFIRM_LINK -> R.string.admission_confirm_link
            AdmissionAction.CONSENT -> R.string.admission_consent
            AdmissionAction.ADMIT -> R.string.admission_admit
            AdmissionAction.RECEIVE -> R.string.admission_receive
            AdmissionAction.RETRY -> R.string.admission_retry
            AdmissionAction.RESEND -> R.string.admission_resend
            AdmissionAction.CHALLENGE -> R.string.admission_challenge
            AdmissionAction.VERIFY -> R.string.admission_verify
            AdmissionAction.DECLINE -> R.string.admission_decline
        }

@Composable
internal fun AdmissionSetup(choose: (AdmissionCommand) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.admission_terms))
        Text(stringResource(R.string.admission_sequence))
        Choice(R.string.admission_resume) { choose(AdmissionCommand.Resume) }
        AdmissionRole.entries.forEach { role ->
            Choice(role.label) { choose(AdmissionCommand.Start(role)) }
        }
        CancelAdmission { choose(AdmissionCommand.Cancel) }
    }
}

@Composable
internal fun AdmissionScreen(view: AdmissionView, choose: (AdmissionCommand) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(view.role.label))
        val step = view.instruction()
        Text(step, Modifier.sensitiveData())
        val admissionDecision =
            AdmissionAction.CONSENT in view.actions || AdmissionAction.ADMIT in view.actions
        view.fingerprint?.let {
            Text(stringResource(R.string.compare_codes))
            Fingerprint(it)
        }
        val deadline = view.deadlineSeconds?.toLong()
        Deadline(deadline)
        if (admissionDecision) Text(stringResource(R.string.admission_terms))
        view.decisionVaultChecks?.let {
            Text(stringResource(R.string.admission_authorizations, it.toInt()))
        }
        val reviewing = view.role == AdmissionRole.CONTACT && AdmissionAction.VERIFY in view.actions
        val actions: @Composable () -> Unit = {
            for (action in view.actions) {
                if (reviewing && action == AdmissionAction.VERIFY) continue
                if (action == AdmissionAction.CONSENT || action == AdmissionAction.ADMIT) {
                    val terms = stringResource(R.string.admission_terms)
                    ConfirmDecision(action.label, "$step\n\n$terms") {
                        choose(AdmissionCommand.Submit(action))
                    }
                } else if (action == AdmissionAction.DECLINE) {
                    DeclineDecision(action.label, deadline) {
                        choose(AdmissionCommand.Submit(action))
                    }
                } else {
                    Choice(action.label) { choose(AdmissionCommand.Submit(action)) }
                }
            }
        }
        if (reviewing) {
            ContactApproval(
                step,
                deadline,
                { choose(AdmissionCommand.Submit(AdmissionAction.VERIFY)) },
                actions,
            )
        } else {
            actions()
        }
        if (view.hasPacket) {
            Choice(R.string.admission_export) { choose(AdmissionCommand.Export) }
        }
        CancelAdmission { choose(AdmissionCommand.Cancel) }
    }
}

@Composable
private fun CancelAdmission(cancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        var confirm by remember { mutableStateOf(false) }
        if (confirm) {
            Text(stringResource(R.string.admission_cancel_warning))
            Choice(R.string.admission_cancel_confirm, cancel)
            Choice(android.R.string.cancel) { confirm = false }
        } else Choice(R.string.admission_cancel) { confirm = true }
    }
}

@Composable
private fun AdmissionView.instruction(): String {
    val id =
        when (step) {
            AdmissionStep.CARD -> R.string.admission_step_card
            AdmissionStep.FIRST -> R.string.admission_step_first
            AdmissionStep.SETUP -> R.string.admission_step_setup
            AdmissionStep.SECOND -> R.string.admission_step_second
            AdmissionStep.PROOF -> R.string.admission_step_proof
            AdmissionStep.ADMISSION -> R.string.admission_step_admission
            AdmissionStep.NOTICE -> R.string.admission_step_notice
            AdmissionStep.ASK_CONSENT -> R.string.admission_step_ask_consent
            AdmissionStep.PERMISSION -> R.string.admission_step_permission
            AdmissionStep.PINS -> R.string.admission_step_pins
            AdmissionStep.SUBMISSION -> R.string.admission_step_submission
            AdmissionStep.INTRODUCTION -> R.string.admission_step_introduction
            AdmissionStep.REPLY -> R.string.admission_step_reply
            AdmissionStep.DIRECT -> R.string.admission_step_direct
            AdmissionStep.ACTIVE -> R.string.admission_step_active
            AdmissionStep.REVIEW -> R.string.admission_step_review
            AdmissionStep.WAITING -> R.string.admission_step_waiting
            AdmissionStep.DONE ->
                when (role) {
                    AdmissionRole.BROKER -> R.string.admission_step_done_broker
                    AdmissionRole.CONTACT -> R.string.admission_step_done_contact
                    AdmissionRole.DEVICE -> R.string.admission_step_done
                }
            AdmissionStep.DECLINED ->
                if (role == AdmissionRole.CONTACT) R.string.admission_step_declined_contact
                else R.string.admission_step_declined
        }
    val base = stringResource(id)
    candidate?.let {
        return stringResource(R.string.admission_step_candidate, base, it)
    }
    val name =
        when (peer) {
            AdmissionRole.BROKER -> "D1"
            AdmissionRole.DEVICE -> "D2"
            AdmissionRole.CONTACT -> stringResource(R.string.admission_peer_contact)
            null -> return base
        }
    return stringResource(R.string.admission_step_peer, base, name)
}
