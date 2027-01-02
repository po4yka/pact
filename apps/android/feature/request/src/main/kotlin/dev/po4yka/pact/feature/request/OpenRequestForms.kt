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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.ContactDetail
import dev.po4yka.pact.core.ffi.RequestDraft
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.SavedContact
import java.util.Date
import kotlinx.coroutines.launch

/** The route keeps the draft of [editor] through a new activity. No draft goes to disk. */
internal class DetailsRoute(
    val contact: SavedContact,
    val editor: DetailsEditor = DetailsEditor(),
) : RequestRoute

internal class DetailsPreview(val draft: RequestDraft, val terms: RequestTerms)

/** A late keyboard change invalidates both the pending check and any visible terms. */
internal class DetailsEditor {
    var phone by mutableStateOf(true)
        private set

    var value by mutableStateOf("")
        private set

    var deferred by mutableStateOf(false)

    var checked by mutableStateOf<DetailsPreview?>(null)
        private set

    var error by mutableStateOf(false)
        private set

    var waiting by mutableStateOf(false)
        private set

    fun choose(phoneNumber: Boolean) {
        phone = phoneNumber
        edit(value)
    }

    fun edit(next: String) {
        value = next
        checked = null
        error = false
    }

    suspend fun check(preview: suspend (RequestDraft) -> RequestTerms) {
        if (waiting) return
        waiting = true
        val typedValue = value
        val typedPhone = phone
        val number = typedValue.filterNot(Char::isWhitespace)
        val draft =
            RequestDraft.Details(
                if (typedPhone) ContactDetail.PhoneNumber(number)
                else ContactDetail.BankAccount(number),
            )
        try {
            val terms = preview(draft)
            if (value == typedValue && phone == typedPhone) checked = DetailsPreview(draft, terms)
        } catch (_: RequestException) {
            if (value == typedValue && phone == typedPhone) error = true
        } finally {
            waiting = false
        }
    }
}

/** The form of a request to confirm a number or an account (ADR-053). */
@Composable
internal fun DetailsScreen(
    editor: DetailsEditor,
    contact: String,
    preview: suspend (RequestDraft) -> RequestTerms,
    send: (RequestDraft, Boolean) -> Unit,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    sending: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    RequestScaffold(stringResource(R.string.details_title), close, modifier) { padding ->
        val result = editor.checked
        LazyColumn(
            Modifier.fillMaxSize().consumeWindowInsets(padding),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Paragraph(
                    stringResource(R.string.details_recipient, contact),
                    Modifier.sensitiveData(),
                )
            }
            if (result == null) {
                detailsDraft(editor) { scope.launch { editor.check(preview) } }
            } else {
                terms(result.terms)
                signItems(
                    editor.deferred,
                    { editor.deferred = it },
                    sending,
                    R.string.prompt_request,
                    sign = { if (editor.checked === result) send(result.draft, editor.deferred) },
                    edit = { editor.edit(editor.value) },
                )
            }
        }
    }
}

/** The actions below checked terms. Without [sign] the screen is a local preview. */
internal fun LazyListScope.signItems(
    deferred: Boolean,
    onDeferred: (Boolean) -> Unit,
    sending: Boolean,
    label: Int,
    sign: (() -> Unit)? = null,
    edit: () -> Unit,
) {
    if (sign != null) {
        item {
            ListItem(
                trailingContent = {
                    Switch(deferred, onCheckedChange = null, enabled = !sending)
                },
                modifier =
                    Modifier.toggleable(
                        deferred,
                        enabled = !sending,
                        role = Role.Switch,
                        onValueChange = onDeferred,
                    ),
            ) {
                Text(stringResource(R.string.deferred_reply))
            }
        }
        item {
            Paragraph(
                stringResource(
                    if (deferred) R.string.deferred_limit else R.string.freshness_interactive,
                ),
            )
        }
        item { Paragraph(stringResource(R.string.prompts_two)) }
        item {
            Button(sign, Modifier.fillMaxWidth().padding(horizontal = 16.dp), enabled = !sending) {
                Text(stringResource(label))
            }
        }
    }
    item {
        TextButton(edit, Modifier.fillMaxWidth(), enabled = !sending) {
            Text(stringResource(R.string.payment_edit))
        }
    }
}

private fun LazyListScope.detailsDraft(editor: DetailsEditor, check: () -> Unit) {
    item {
        Column(Modifier.padding(horizontal = 16.dp).selectableGroup()) {
            Option(stringResource(R.string.details_phone), editor.phone) { editor.choose(true) }
            Option(stringResource(R.string.details_account), !editor.phone) {
                editor.choose(false)
            }
        }
    }
    item {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Field(
                if (editor.phone) R.string.details_phone else R.string.details_account,
                editor.value,
                enabled = !editor.waiting,
                type = if (editor.phone) KeyboardType.Phone else KeyboardType.Ascii,
                wrap = true,
                hint =
                    if (editor.phone) R.string.details_phone_hint
                    else R.string.payment_hint_account,
                error = R.string.request_value_invalid.takeIf { editor.error },
                change = editor::edit,
            )
        }
    }
    item { Paragraph(stringResource(R.string.details_note)) }
    item {
        Button(
            onClick = check,
            enabled = !editor.waiting,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            Text(stringResource(R.string.payment_check))
        }
    }
}

/** Who asks for the money, in the words of the user. */
@Composable
internal fun RequesterField(editor: PaymentEditor) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Field(
            R.string.opinion_requester,
            editor.requester,
            enabled = !editor.waiting,
            wrap = true,
            hint = R.string.opinion_requester_hint,
            error = R.string.request_value_invalid.takeIf { editor.requesterInvalid },
            change = editor::editRequester,
        )
    }
}

/** The rows for the new request types that the core offers with the selected contact. */
@Composable
internal fun OpenRequestRows(model: InboxModel, book: ContactBook, contact: SavedContact) {
    if (RequestKind.DetailsConfirmation in contact.requestKinds) {
        DirectoryRow(R.string.details_ask, R.drawable.request_check) {
            model.withSelection(book, action = model.drafts::details)
        }
    }
    if (RequestKind.PaymentOpinion in contact.requestKinds) {
        DirectoryRow(R.string.opinion_ask, R.drawable.request_info) {
            model.withSelection(book, action = model.drafts::opinion)
        }
    }
}

/**
 * When the other request types open for a remote contact. The core gives no time after the wait.
 */
@Composable
internal fun OpensAtNote(contact: SavedContact, modifier: Modifier = Modifier) {
    val opens = contact.opensAt ?: return
    Text(
        stringResource(R.string.requests_open_on, dateTimeFormat().format(Date.from(opens))),
        modifier.sensitiveData(),
        style = MaterialTheme.typography.bodyMedium,
    )
}
