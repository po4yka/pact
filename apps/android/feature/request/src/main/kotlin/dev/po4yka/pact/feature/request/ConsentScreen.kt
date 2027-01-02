// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.DeviceChange
import dev.po4yka.pact.core.ffi.FamilyTask
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact

internal sealed interface ProposalDraft {
    class Action(val input: Consent.Family) : ProposalDraft

    class Device(val change: DeviceChange) : ProposalDraft
}

internal class ConsentEditor {
    var draft by mutableStateOf<ProposalDraft?>(null)
        private set

    var checked by mutableStateOf<Consent?>(null)
        private set

    var waiting by mutableStateOf(false)
        private set

    var error by mutableStateOf(false)
        private set

    fun edit(value: ProposalDraft?) {
        draft = value
        checked = null
        error = false
    }

    suspend fun check(api: PersistentRequests, current: ProposalDraft, device: SavedContact?) {
        if (draft !== current || waiting || checked != null) return
        waiting = true
        try {
            val result =
                when (current) {
                    is ProposalDraft.Action -> api.preview(current.input)
                    is ProposalDraft.Device -> api.target(checkNotNull(device), current.change)
                }
            if (draft === current) checked = result
        } catch (exception: RequestException) {
            if (current !is ProposalDraft.Action || exception.failure != RequestFailure.Rejected)
                throw exception
            if (draft === current) error = true
        } finally {
            waiting = false
        }
    }
}

@Composable
internal fun ConsentScreen(
    route: RequestRoute.Proposal,
    model: InboxModel,
    modifier: Modifier = Modifier,
) {
    val editor = route.editor
    val sending by model.sending.collectAsState()
    RequestScaffold(stringResource(R.string.consent_title), model::back, modifier) { padding ->
        val result = editor.checked
        val draft = editor.draft
        LazyColumn(
            Modifier.fillMaxSize().consumeWindowInsets(padding),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Paragraph(
                    stringResource(R.string.consent_to, route.contact.label),
                    Modifier.sensitiveData(),
                )
            }
            when {
                result != null ->
                    consentPreview(editor, result, sending) { model.drafts.sendConsent(route, it) }
                draft == null -> proposalChoices(editor)
                else ->
                    proposalInput(route, editor, draft) { device ->
                        model.checkProposal(route) { editor.check(it, draft, device) }
                    }
            }
        }
    }
}

private fun InboxModel.checkProposal(
    screen: RequestRoute.Proposal,
    check: suspend (PersistentRequests) -> Unit,
) {
    if (screen !== route.value || screen.contact !== book.value?.selected) return
    val api = persistent ?: return
    launchExclusive { check(api) }
}

private fun LazyListScope.proposalChoices(editor: ConsentEditor) {
    FamilyTask.entries.forEach { task ->
        item {
            Choice(task.label()) {
                editor.edit(ProposalDraft.Action(Consent.Family(task, "", "", "")))
            }
        }
    }
    DeviceChange.entries.forEach { change ->
        item { Choice(change.label()) { editor.edit(ProposalDraft.Device(change)) } }
    }
}

@Composable
private fun Choice(label: Int, choose: () -> Unit) {
    OutlinedButton(choose, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(stringResource(label))
    }
}

private fun LazyListScope.proposalInput(
    route: RequestRoute.Proposal,
    editor: ConsentEditor,
    draft: ProposalDraft,
    check: (SavedContact?) -> Unit,
) {
    if (editor.error)
        item {
            Text(
                stringResource(R.string.consent_error),
                Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.error,
            )
        }
    when (draft) {
        is ProposalDraft.Action ->
            item {
                ActionFields(draft.input, !editor.waiting) { value ->
                    if (draft === editor.draft) editor.edit(ProposalDraft.Action(value))
                }
                Button(
                    { check(null) },
                    Modifier.fillMaxWidth().padding(16.dp),
                    enabled = !editor.waiting,
                ) {
                    Text(stringResource(R.string.payment_check))
                }
            }
        is ProposalDraft.Device -> {
            item {
                Paragraph(stringResource(draft.change.label()))
                Paragraph(stringResource(R.string.consent_select))
            }
            items(route.devices.size) { index ->
                val device = route.devices[index]
                OutlinedButton(
                    { check(device) },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).sensitiveData(),
                    enabled = !editor.waiting,
                ) {
                    Text(device.label, Modifier.sensitiveData())
                }
            }
        }
    }
    item {
        TextButton({ editor.edit(null) }, Modifier.fillMaxWidth(), enabled = !editor.waiting) {
            Text(stringResource(R.string.consent_choose))
        }
    }
}

@Composable
private fun ActionFields(input: Consent.Family, enabled: Boolean, edit: (Consent.Family) -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(input.task.label()))
        Field(input.task.subjectLabel(), input.subject, enabled) { edit(input.copy(subject = it)) }
        Field(R.string.consent_place, input.place, enabled) { edit(input.copy(place = it)) }
        ConsentTimeField(input.atUtc, enabled) { edit(input.copy(atUtc = it)) }
        Text(stringResource(R.string.consent_format))
    }
}

private fun LazyListScope.consentPreview(
    editor: ConsentEditor,
    result: Consent,
    sending: Boolean,
    send: (Consent) -> Unit,
) {
    terms(result)
    item { Paragraph(stringResource(R.string.prompts_two)) }
    item {
        Button(
            { if (editor.checked === result) send(result) },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            enabled = !sending,
        ) {
            Text(stringResource(R.string.prompt_request))
        }
    }
    item {
        TextButton(
            { editor.edit(editor.draft) },
            Modifier.fillMaxWidth(),
            enabled = !sending,
        ) {
            Text(stringResource(R.string.payment_edit))
        }
    }
}
