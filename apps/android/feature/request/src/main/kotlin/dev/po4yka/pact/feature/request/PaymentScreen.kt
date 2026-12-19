// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.PaymentInput
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestTerms
import kotlinx.coroutines.launch

private class PaymentPreview(val draft: PaymentInput, val terms: RequestTerms.ClaimConfirmation)

/** Only an exchange with a selected peer can supply a signing action. */
@Composable
fun PaymentScreen(
    preview: suspend (PaymentInput) -> RequestTerms.ClaimConfirmation,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    contact: String? = null,
    send: ((PaymentInput) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var checked by remember(contact) { mutableStateOf<PaymentPreview?>(null) }
    var input by remember(contact) { mutableStateOf(PaymentInput("", "", "", "", "")) }
    var error by remember { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    RequestScaffold(stringResource(R.string.payment_title), close, modifier) { padding ->
        val result = checked
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                if (contact == null) Paragraph(stringResource(R.string.payment_local))
                else
                    Paragraph(
                        stringResource(R.string.payment_question, contact),
                        Modifier.sensitiveData(),
                    )
            }
            if (result == null) {
                item {
                    PaymentFields(input, enabled = !waiting) {
                        input = it
                        error = false
                    }
                }
                if (error) {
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
                        onClick = {
                            if (!waiting) {
                                waiting = true
                                val draft = input
                                scope.launch {
                                    try {
                                        checked = PaymentPreview(draft, preview(draft))
                                    } catch (_: RequestException) {
                                        error = true
                                    } finally {
                                        waiting = false
                                    }
                                }
                            }
                        },
                        enabled = !waiting,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Text(stringResource(R.string.payment_check))
                    }
                }
            } else {
                terms(result.terms)
                if (send != null && contact != null) {
                    item { Paragraph(stringResource(R.string.prompts_two)) }
                    item {
                        Button(
                            { send(result.draft) },
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        ) {
                            Text(stringResource(R.string.payment_sign))
                        }
                    }
                }
                item {
                    TextButton({ checked = null }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.payment_edit))
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentFields(input: PaymentInput, enabled: Boolean, change: (PaymentInput) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Field(R.string.terms_amount, input.amount, enabled, KeyboardType.Decimal) {
            change(input.copy(amount = it))
        }
        Field(
            R.string.payment_currency,
            input.currency,
            enabled,
            KeyboardType.Ascii,
            capitals = true,
        ) {
            change(input.copy(currency = it))
        }
        Field(R.string.terms_payee, input.beneficiary, enabled) {
            change(input.copy(beneficiary = it))
        }
        Field(R.string.terms_account, input.account, enabled, KeyboardType.Ascii) {
            change(input.copy(account = it))
        }
        Field(R.string.terms_purpose, input.purpose, enabled) {
            change(input.copy(purpose = it))
        }
    }
}

@Composable
private fun Field(
    label: Int,
    value: String,
    enabled: Boolean,
    type: KeyboardType = KeyboardType.Text,
    capitals: Boolean = false,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = change,
        modifier = Modifier.fillMaxWidth().sensitiveData(),
        label = { Text(stringResource(label)) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = type,
                autoCorrectEnabled = false,
                capitalization =
                    if (capitals) KeyboardCapitalization.Characters
                    else KeyboardCapitalization.None,
            ),
    )
}
