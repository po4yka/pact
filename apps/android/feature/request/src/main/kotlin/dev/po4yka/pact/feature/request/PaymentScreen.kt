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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PaymentField
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestTerms
import kotlinx.coroutines.launch

internal class PaymentPreview(val draft: PaymentInput, val terms: RequestTerms)

/** A late keyboard change invalidates both the pending check and any visible terms. */
internal class PaymentEditor(val opinion: Boolean = false) {
    /** Who asks for the money. Only a request for an opinion has this text. */
    var requester by mutableStateOf("")
        private set

    var requesterInvalid by mutableStateOf(false)
        private set

    val claimedRequester: String
        get() = requester.trim()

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

    fun editRequester(value: String) {
        checked = null
        requesterInvalid = false
        error = false
        requester = value.filterNot { it == '\n' || it == '\r' }
    }

    fun edit(value: PaymentInput) {
        checked = null
        error = false
        invalid = null
        input = value
    }

    suspend fun check(
        diagnose: suspend (PaymentInput) -> PaymentField?,
        preview: suspend (PaymentInput) -> RequestTerms,
    ) {
        if (waiting) return
        if (opinion && claimedRequester.encodeToByteArray().size !in 1..MAX_REQUESTER_BYTES) {
            requesterInvalid = true
            return
        }
        requesterInvalid = false
        waiting = true
        val typed = input
        val typedRequester = requester
        val draft = typed.copy(account = typed.account.filterNot(Char::isWhitespace))
        try {
            val terms = preview(draft)
            if (unchanged(typed, typedRequester)) checked = PaymentPreview(draft, terms)
        } catch (refusal: RequestException) {
            if (unchanged(typed, typedRequester)) {
                val diagnosis =
                    try {
                        Result.success(diagnose(draft))
                    } catch (failure: RequestException) {
                        Result.failure(failure)
                    }
                if (unchanged(typed, typedRequester)) show(refusal, diagnosis)
            }
        } finally {
            waiting = false
        }
    }

    private fun unchanged(typed: PaymentInput, typedRequester: String) =
        input === typed && requester == typedRequester

    private fun show(refusal: RequestException, diagnosis: Result<PaymentField?>) {
        invalid = diagnosis.getOrNull()
        val rejected = opinion && refusal.failure == RequestFailure.Rejected
        if (rejected && diagnosis.isSuccess && invalid == null) requesterInvalid = true
        else error = invalid == null
    }
}

/** The limit of the protocol for the name of who asks for the money. */
private const val MAX_REQUESTER_BYTES = 128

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
    preview: suspend (PaymentInput) -> RequestTerms,
    diagnose: suspend (PaymentInput) -> PaymentField?,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    contact: String? = null,
    sending: Boolean = false,
    send: ((PaymentInput, Boolean) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val check: () -> Unit = { scope.launch { editor.check(diagnose, preview) } }
    val title = if (editor.opinion) R.string.opinion_title else R.string.payment_title
    RequestScaffold(stringResource(title), close, modifier) { padding ->
        val result = editor.checked
        LazyColumn(
            Modifier.fillMaxSize().consumeWindowInsets(padding),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { PaymentQuestion(contact, editor.opinion) }
            if (result == null) {
                paymentDraft(editor, check)
            } else {
                paymentActions(result, contact, sending, send, editor)
            }
        }
    }
}

@Composable
private fun PaymentQuestion(contact: String?, opinion: Boolean) {
    if (contact == null) Paragraph(stringResource(R.string.payment_local))
    else if (opinion)
        Column {
            Paragraph(stringResource(R.string.opinion_recipient, contact), Modifier.sensitiveData())
            Paragraph(stringResource(R.string.opinion_choose_person))
        }
    else Paragraph(stringResource(R.string.payment_question, contact), Modifier.sensitiveData())
}

private fun LazyListScope.paymentDraft(
    editor: PaymentEditor,
    check: () -> Unit,
) {
    item { PaymentFields(editor.input, enabled = !editor.waiting, editor.invalid, editor::edit) }
    if (editor.opinion) item { RequesterField(editor) }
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
    signItems(
        editor.deferred,
        { editor.deferred = it },
        sending,
        if (editor.opinion) R.string.prompt_request else R.string.payment_sign,
        sign =
            if (send != null && contact != null)
                ({ if (editor.checked === result) send(result.draft, editor.deferred) })
            else null,
        edit = { editor.edit(editor.input) },
    )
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
