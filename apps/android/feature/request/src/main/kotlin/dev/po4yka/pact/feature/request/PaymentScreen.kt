// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PaymentField
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestTerms
import kotlinx.coroutines.launch

internal class PaymentPreview(val draft: PaymentInput, val terms: RequestTerms.ClaimConfirmation)

/** A late keyboard change invalidates both the pending check and any visible terms. */
internal class PaymentEditor {
    var invalid by mutableStateOf<PaymentField?>(null)
        private set

    var input by mutableStateOf(PaymentInput("", "", "", "", ""))
        private set

    var deferred by mutableStateOf(false)

    var checked by mutableStateOf<PaymentPreview?>(null)
        private set

    var error by mutableStateOf(false)
        private set

    var waiting by mutableStateOf(false)
        private set

    fun edit(value: PaymentInput) {
        checked = null
        error = false
        invalid = null
        input = value
    }

    suspend fun check(
        diagnose: suspend (PaymentInput) -> PaymentField?,
        preview: suspend (PaymentInput) -> RequestTerms.ClaimConfirmation,
    ) {
        if (waiting) return
        waiting = true
        val typed = input
        val draft = typed.copy(account = typed.account.filterNot(Char::isWhitespace))
        try {
            val terms = preview(draft)
            if (input === typed) checked = PaymentPreview(draft, terms)
        } catch (_: RequestException) {
            if (input === typed) {
                val field =
                    try {
                        diagnose(draft)
                    } catch (_: RequestException) {
                        null
                    }
                if (input === typed) {
                    invalid = field
                    error = field == null
                }
            }
        } finally {
            waiting = false
        }
    }
}

/** The local preview of a payment. Its draft ends with the screen. */
@Composable
fun PaymentScreen(
    preview: suspend (PaymentInput) -> RequestTerms.ClaimConfirmation,
    diagnose: suspend (PaymentInput) -> PaymentField?,
    close: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PaymentScreen(remember { PaymentEditor() }, preview, diagnose, close, modifier)
}

/** Only an exchange with a selected peer can supply a signing action. */
@Composable
internal fun PaymentScreen(
    editor: PaymentEditor,
    preview: suspend (PaymentInput) -> RequestTerms.ClaimConfirmation,
    diagnose: suspend (PaymentInput) -> PaymentField?,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    contact: String? = null,
    sending: Boolean = false,
    send: ((PaymentInput, Boolean) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val check: () -> Unit = { scope.launch { editor.check(diagnose, preview) } }
    RequestScaffold(stringResource(R.string.payment_title), close, modifier) { padding ->
        val result = editor.checked
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { PaymentQuestion(contact) }
            if (result == null) {
                paymentDraft(editor, check)
            } else {
                paymentActions(result, contact, sending, send, editor)
            }
        }
    }
}

@Composable
private fun PaymentQuestion(contact: String?) {
    if (contact == null) Paragraph(stringResource(R.string.payment_local))
    else Paragraph(stringResource(R.string.payment_question, contact), Modifier.sensitiveData())
}

private fun LazyListScope.paymentDraft(
    editor: PaymentEditor,
    check: () -> Unit,
) {
    item { PaymentFields(editor.input, enabled = !editor.waiting, editor.invalid, editor::edit) }
    if (editor.error) {
        item {
            Text(
                stringResource(R.string.payment_error),
                Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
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

private fun LazyListScope.paymentActions(
    result: PaymentPreview,
    contact: String?,
    sending: Boolean,
    send: ((PaymentInput, Boolean) -> Unit)?,
    editor: PaymentEditor,
) {
    terms(result.terms)
    if (send != null && contact != null) {
        item {
            ListItem(
                trailingContent = {
                    Switch(editor.deferred, onCheckedChange = null, enabled = !sending)
                },
                modifier =
                    Modifier.toggleable(
                        editor.deferred,
                        enabled = !sending,
                        role = Role.Switch,
                    ) {
                        editor.deferred = it
                    },
            ) {
                Text(stringResource(R.string.deferred_reply))
            }
        }
        item {
            Paragraph(
                stringResource(
                    if (editor.deferred) R.string.deferred_limit
                    else R.string.freshness_interactive,
                ),
            )
        }
        item { Paragraph(stringResource(R.string.prompts_two)) }
        item {
            Button(
                { if (editor.checked === result) send(result.draft, editor.deferred) },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                enabled = !sending,
            ) {
                Text(stringResource(R.string.payment_sign))
            }
        }
    }
    item {
        TextButton(
            { editor.edit(editor.input) },
            Modifier.fillMaxWidth(),
            enabled = !sending,
        ) {
            Text(stringResource(R.string.payment_edit))
        }
    }
}

@Composable
private fun PaymentFields(
    input: PaymentInput,
    enabled: Boolean,
    invalid: PaymentField?,
    change: (PaymentInput) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AmountField(input, enabled, invalid, change)
        Field(
            R.string.payment_currency,
            input.currency,
            enabled,
            KeyboardType.Ascii,
            capitals = true,
            error = R.string.payment_bad_currency.takeIf { invalid == PaymentField.Currency },
        ) {
            change(input.copy(currency = it))
        }
        Field(
            R.string.terms_payee,
            input.beneficiary,
            enabled,
            wrap = true,
            error = R.string.payment_bad_beneficiary.takeIf { invalid == PaymentField.Beneficiary },
        ) {
            change(input.copy(beneficiary = it))
        }
        Field(
            R.string.terms_account,
            input.account,
            enabled,
            KeyboardType.Ascii,
            wrap = true,
            hint = R.string.payment_hint_account,
            error = R.string.payment_bad_account.takeIf { invalid == PaymentField.Account },
        ) {
            change(input.copy(account = it))
        }
        Field(
            R.string.terms_purpose,
            input.purpose,
            enabled,
            wrap = true,
            error = R.string.payment_bad_purpose.takeIf { invalid == PaymentField.Purpose },
        ) {
            change(input.copy(purpose = it))
        }
    }
}

@Composable
private fun AmountField(
    input: PaymentInput,
    enabled: Boolean,
    invalid: PaymentField?,
    change: (PaymentInput) -> Unit,
) {
    Field(
        R.string.terms_amount,
        input.amount,
        enabled,
        KeyboardType.Decimal,
        hint = R.string.payment_hint_amount,
        error = R.string.payment_bad_amount.takeIf { invalid == PaymentField.Amount },
    ) {
        change(input.copy(amount = it))
    }
}

@Composable
internal fun Field(
    label: Int,
    value: String,
    enabled: Boolean,
    type: KeyboardType = KeyboardType.Text,
    capitals: Boolean = false,
    wrap: Boolean = false,
    hint: Int? = null,
    error: Int? = null,
    change: (String) -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(error, enabled) {
        if (error != null && enabled) focus.requestFocus()
    }
    val support = error ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth().focusRequester(focus).sensitiveData(),
        isError = error != null,
        supportingText = if (support == null) null else ({ Text(stringResource(support)) }),
        label = { Text(stringResource(label)) },
        singleLine = !wrap,
        enabled = enabled,
        keyboardOptions =
            KeyboardOptions(
                imeAction = if (wrap) ImeAction.Done else ImeAction.Default,
                keyboardType = type,
                autoCorrectEnabled = false,
                capitalization =
                    if (capitals) KeyboardCapitalization.Characters
                    else KeyboardCapitalization.None,
            ),
    )
}
