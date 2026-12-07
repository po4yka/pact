// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import uniffi.approval_exchange.QuorumResult
import uniffi.approval_exchange.QuorumRole
import uniffi.approval_exchange.QuorumScope

private val QuorumRole.label: Int
    get() =
        when (this) {
            QuorumRole.COLLECTOR -> R.string.collector
            QuorumRole.VOTER -> R.string.voter
            QuorumRole.RELAY -> R.string.relay
            QuorumRole.READER -> R.string.reader
        }

private val QuorumScope.label: Int
    get() =
        when (this) {
            QuorumScope.IDENTITY -> R.string.identity
            QuorumScope.RELATIONSHIP -> R.string.relationship
        }

@Composable
internal fun QuorumSetup(start: (QuorumTrial) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        var role by remember { mutableStateOf(QuorumRole.COLLECTOR) }
        var scope by remember { mutableStateOf(QuorumScope.IDENTITY) }
        var circle by remember { mutableStateOf(false) }
        Text(stringResource(R.string.quorum_terms))
        Text(stringResource(R.string.quorum_instructions))
        Column(Modifier.selectableGroup()) {
            QuorumRole.entries.forEach { Option(it.label, it == role) { role = it } }
        }
        Column(Modifier.selectableGroup()) {
            QuorumScope.entries.forEach { Option(it.label, it == scope) { scope = it } }
        }
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .sensitiveData()
                .toggleable(circle, role = Role.Checkbox, onValueChange = { circle = it }),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(circle, onCheckedChange = null)
            Text(stringResource(R.string.circle))
        }
        Text(stringResource(R.string.quorum_disclosure))
        Choice(R.string.start_quorum) { start(QuorumTrial(role, scope, circle)) }
    }
}

@Composable
private fun Option(label: Int, selected: Boolean, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .sensitiveData()
            .selectable(selected, role = Role.RadioButton, onClick = select),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected, onClick = null)
        Text(stringResource(label))
    }
}

@Composable
internal fun QuorumScreen(state: QuorumState, details: String, choose: (QuorumAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val trial = state.trial
        Text(
            stringResource(
                R.string.quorum_settings,
                stringResource(trial.role.label),
                stringResource(trial.scope.label),
                stringResource(if (trial.commonCircle) R.string.circle_yes else R.string.circle_no),
            ),
            Modifier.sensitiveData(),
        )
        if (state.step != QuorumStep.REVIEW) Text(stringResource(R.string.quorum_terms))
        when (state.step) {
            QuorumStep.CARDS,
            QuorumStep.INTRODUCTIONS -> {
                val cards = state.step == QuorumStep.CARDS
                Text(stringResource(R.string.share_roster, state.count))
                Choice(if (cards) R.string.read_card else R.string.next_intro) {
                    choose(if (cards) QuorumAction.READ_CARD else QuorumAction.READ_INTRO)
                }
            }
            QuorumStep.FIRST_MATCH,
            QuorumStep.SECOND_MATCH -> {
                val first = state.step == QuorumStep.FIRST_MATCH
                Text(stringResource(R.string.quorum_compare, if (first) 1 else 2))
                Text(details, Modifier.sensitiveData(), fontFamily = FontFamily.Monospace)
                Choice(R.string.quorum_match) {
                    choose(if (first) QuorumAction.INTRODUCE else QuorumAction.CONFIRM)
                }
            }
            QuorumStep.REVIEW -> {
                Text(details, Modifier.sensitiveData())
                when (trial.role) {
                    QuorumRole.COLLECTOR,
                    QuorumRole.VOTER -> Vote { choose(QuorumAction.VOTE) }
                    QuorumRole.RELAY -> ReceiveEvent(R.string.from_collector, choose)
                    QuorumRole.READER -> {
                        if (trial.scope == QuorumScope.RELATIONSHIP)
                            Text(stringResource(R.string.forward_blocked))
                        else
                            ReceiveEvent(
                                if (trial.commonCircle) R.string.from_relay
                                else R.string.no_circle_at_relay,
                                choose,
                            )
                    }
                }
            }
            QuorumStep.COLLECT -> {
                Text(stringResource(R.string.collect_vote))
                Choice(R.string.apply_vote) { choose(QuorumAction.COLLECT) }
            }
            QuorumStep.AWAIT -> ReceiveEvent(R.string.vote_ready, choose)
            QuorumStep.RESULT -> EventResult(state, choose)
        }
    }
}

@Composable
private fun Vote(sign: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.confirm_vote))
            Choice(R.string.sign_vote, sign)
            Choice(android.R.string.cancel) { confirming = false }
        }
    } else Choice(R.string.propose_vote) { confirming = true }
}

@Composable
private fun ReceiveEvent(message: Int, choose: (QuorumAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(message))
        Choice(R.string.apply_event) { choose(QuorumAction.APPLY) }
    }
}

@Composable
private fun EventResult(state: QuorumState, choose: (QuorumAction) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val label =
            when (checkNotNull(state.result)) {
                QuorumResult.APPLIED -> R.string.event_applied
                QuorumResult.DUPLICATE -> R.string.event_duplicate
                QuorumResult.CONFLICT -> R.string.event_conflict
            }
        Text(stringResource(label), Modifier.sensitiveData())
        if (state.result != QuorumResult.CONFLICT) {
            state.destination?.let {
                Text(
                    stringResource(R.string.copy_event, stringResource(it.label)),
                    Modifier.sensitiveData(),
                )
            }
            if (state.trial.role == QuorumRole.COLLECTOR) {
                Text(stringResource(R.string.separate_exports))
                Choice(R.string.to_voter) { choose(QuorumAction.SEND_VOTER) }
                Choice(R.string.to_relay) { choose(QuorumAction.SEND_RELAY) }
            } else {
                if (state.trial.role == QuorumRole.RELAY) {
                    if (state.trial.scope == QuorumScope.IDENTITY && state.trial.commonCircle) {
                        Choice(R.string.to_reader) { choose(QuorumAction.FORWARD) }
                    } else Text(stringResource(R.string.forward_blocked))
                }
                Choice(R.string.repeat_event) { choose(QuorumAction.APPLY) }
            }
        }
    }
}
