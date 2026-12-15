// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import kotlinx.coroutines.delay

private enum class Setup {
    CONTACT,
    QUORUM,
    ADMISSION,
}

@Composable
internal fun ExchangeScreen(
    screen: ScreenState,
    signingSupported: Boolean,
    proofSupported: Boolean,
    perform: (Operation, Boolean) -> Unit,
    stop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxSize()) {
        var setup by remember(screen.stage) { mutableStateOf(Setup.CONTACT) }
        key(screen.stage, screen.update, setup, screen.quorum?.step, screen.quorum?.destination) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stringResource(R.string.app_name),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                screen.message?.let { Text(stringResource(it)) }
                if (screen.stage == Stage.START) {
                    if (!signingSupported) Text(stringResource(R.string.no_signing))
                    else if (!screen.busy) {
                        when (setup) {
                            Setup.QUORUM -> QuorumSetup { perform(it, false) }
                            Setup.ADMISSION -> AdmissionSetup { perform(it, false) }
                            Setup.CONTACT -> {
                                Start(proofSupported) { perform(Action.START, it) }
                                Choice(R.string.quorum_setup) { setup = Setup.QUORUM }
                                Choice(R.string.admission_setup) { setup = Setup.ADMISSION }
                            }
                        }
                        if (setup != Setup.CONTACT) {
                            Choice(android.R.string.cancel) { setup = Setup.CONTACT }
                        }
                    }
                } else if (!screen.busy && screen.update != null) {
                    Deadline(screen.deadline)
                    KeyUpdate(screen.update) { perform(it, false) }
                } else if (!screen.busy) {
                    Step(screen) { perform(it, false) }
                }
                if (screen.busy) Text(stringResource(R.string.working))
                if (screen.busy || screen.stage != Stage.START) {
                    TextButton(stop, Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(
                                if (screen.stage == Stage.ADMISSION || setup == Setup.ADMISSION)
                                    R.string.admission_lock
                                else R.string.end_session,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Start(supported: Boolean, start: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        var proof by remember { mutableStateOf(false) }
        Text(stringResource(R.string.test_scope))
        Text(stringResource(R.string.transfer))
        Text(stringResource(R.string.requirements))
        if (supported) {
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(
                        value = proof,
                        role = Role.Checkbox,
                        onValueChange = { proof = it },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = proof, onCheckedChange = null)
                Text(stringResource(R.string.offer_confirmation), Modifier.padding(12.dp))
            }
        } else Text(stringResource(R.string.no_confirmation))
        Button(onClick = { start(proof) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.begin))
        }
    }
}

@Composable
private fun Step(screen: ScreenState, choose: (Operation) -> Unit) {
    when (screen.stage) {
        Stage.START -> Unit
        Stage.ADMISSION -> AdmissionScreen(checkNotNull(screen.admission), choose)
        Stage.QUORUM -> QuorumScreen(checkNotNull(screen.quorum), screen.details, choose)
        Stage.OFFER -> {
            Text(stringResource(R.string.swap_offers))
            Choice(R.string.read_offer) { choose(Action.READ_OFFER) }
        }
        Stage.FIRST_MATCH,
        Stage.SECOND_MATCH -> {
            Text(stringResource(R.string.compare_codes))
            Text(screen.details, Modifier.sensitiveData(), fontFamily = FontFamily.Monospace)
            Choice(R.string.match) {
                choose(
                    if (screen.stage == Stage.FIRST_MATCH) Action.MATCH_OFFER
                    else Action.MATCH_INTRODUCTION,
                )
            }
        }
        Stage.INTRODUCTION -> {
            Text(stringResource(R.string.swap_introductions))
            Choice(R.string.read_introduction) { choose(Action.READ_INTRODUCTION) }
        }
        Stage.PAIRED -> {
            Text(stringResource(R.string.paired))
            Choice(R.string.request) { choose(Action.ASK) }
            Choice(R.string.read_request) { choose(Action.READ_REQUEST) }
            RotateKey { choose(Action.ROTATE) }
            Choice(R.string.read_key_offer) { choose(Action.CHALLENGE) }
        }
        Stage.REQUEST -> {
            Text(stringResource(R.string.request_ready))
            Deadline(screen.deadline)
            Choice(R.string.read_reply) { choose(Action.READ_RESPONSE) }
            Text(stringResource(R.string.rotate_waiting))
            RotateKey { choose(Action.ROTATE) }
        }
        Stage.REVIEW -> Review(screen, choose)
        Stage.RESPONSE -> {
            Text(stringResource(R.string.reply_ready))
            Deadline(screen.deadline)
            Choice(R.string.resend) { choose(Action.RESEND) }
            Text(stringResource(R.string.update_saved_reply))
            Choice(R.string.read_key_offer) { choose(Action.CHALLENGE) }
        }
        Stage.WAITING -> {
            Text(stringResource(R.string.wait_for_exported_reply))
            Deadline(screen.deadline)
            Choice(R.string.read_reply) { choose(Action.READ_RESPONSE) }
        }
        Stage.RESPONSE_BLOCKED -> Text(stringResource(R.string.blocked_reply))
        Stage.REVIEW_CLOSED -> Text(stringResource(R.string.closed_request))
        Stage.RESULT -> Text(screen.details, Modifier.sensitiveData())
    }
}

@Composable
private fun RotateKey(rotate: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.rotate_warning))
            Choice(R.string.confirm_rotation, rotate)
            Choice(android.R.string.cancel) { confirming = false }
        }
    } else Choice(R.string.rotate_key) { confirming = true }
}

@Composable
private fun KeyUpdate(step: UpdateStep, choose: (Action) -> Unit) {
    when (step) {
        UpdateStep.OFFER -> {
            Text(stringResource(R.string.key_offer_ready))
            Choice(R.string.read_challenge) { choose(Action.PROVE) }
        }
        UpdateStep.CHALLENGE -> {
            Text(stringResource(R.string.challenge_ready))
            Choice(R.string.read_proof) { choose(Action.ACCEPT_KEY) }
        }
        UpdateStep.PROOF -> {
            Text(stringResource(R.string.key_proof_ready))
            Choice(R.string.copied_proof) { choose(Action.PROOF_COPIED) }
        }
    }
}

@Composable
internal fun Choice(title: Int, action: () -> Unit) {
    OutlinedButton(action, Modifier.fillMaxWidth().sensitiveData()) {
        Text(stringResource(title), Modifier.sensitiveData())
    }
}

@Composable
private fun Review(screen: ScreenState, choose: (Action) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(screen.details, Modifier.sensitiveData())
        Deadline(screen.deadline)
        ContactApproval(screen.deadline, { choose(Action.APPROVE) }) {
            Choice(R.string.decline) { choose(Action.DECLINE) }
            Text(stringResource(R.string.update_during_review))
            Choice(R.string.read_key_offer) { choose(Action.CHALLENGE) }
        }
    }
}

@Composable
internal fun ContactApproval(
    deadline: Long?,
    approve: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (deadline == null) {
        Text(stringResource(R.string.deadline_passed), Modifier.sensitiveData())
        return
    }
    var confirming by remember(deadline) { mutableStateOf(false) }
    val valid = remainingMinutes(deadline) >= 0
    Text(stringResource(R.string.transferable))
    if (confirming) {
        var ready by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(1000L)
            ready = true
        }
        Button(
            { if (beforeDeadline(deadline)) approve() },
            Modifier.fillMaxWidth().sensitiveData(),
            enabled = ready && valid,
        ) {
            Text(stringResource(R.string.sign_reply), Modifier.sensitiveData())
        }
        Choice(android.R.string.cancel) { confirming = false }
    } else {
        Button({ confirming = true }, Modifier.fillMaxWidth().sensitiveData(), enabled = valid) {
            Text(stringResource(R.string.approve), Modifier.sensitiveData())
        }
        content()
    }
}
