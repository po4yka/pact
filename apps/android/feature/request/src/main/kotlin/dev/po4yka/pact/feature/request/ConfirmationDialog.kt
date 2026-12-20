// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.RequestTerms
import kotlinx.coroutines.delay

/** The time in which the approve action of the confirmation step ignores input. */
internal const val INPUT_PROTECTION_MILLIS: Long = 1_000L

/**
 * The confirmation step of an approval (docs/DESIGN.md §5.2, §9.3): an [AlertDialog] that repeats
 * the decision, the intent type, and the critical terms of the same [ReviewModel], with the approve
 * action and "Cancel".
 *
 * The dialog window has `FLAG_SECURE`, hides overlay windows, and ignores touches that another
 * window covers (docs/ARCHITECTURE.md §14.9). The approve action has the input protection of
 * docs/DESIGN.md §5.2.2.
 */
@Composable
internal fun ConfirmationDialog(model: ReviewModel, approve: () -> Unit, cancel: () -> Unit) {
    val request = model.request
    AlertDialog(
        onDismissRequest = cancel,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.confirm_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConfirmationTerms(model)
                if (request.authorizationPrompts == TWO_PROMPTS) {
                    Text(stringResource(R.string.prompts_two))
                }
            }
        },
        confirmButton = {
            ProtectWindow()
            DecisionButton(
                request.decisionLabel(Decision.Approve),
                Decision.Approve,
                enabled = rememberInputReady(rememberStepVisible()),
                onClick = approve,
            )
        },
        dismissButton = {
            TextButton(cancel, Modifier.ignoreReturnKey()) {
                Text(stringResource(R.string.confirm_cancel))
            }
        },
    )
}

@Composable
private fun ConfirmationTerms(model: ReviewModel) {
    val request = model.request
    RequestIdentity(model)
    when (val terms = request.terms) {
        is Consent -> {
            Text(stringResource(terms.question()), Modifier.sensitiveData())
            ConsentDetails(terms, dialog = true)
        }
        RequestTerms.ContactCheck ->
            Text(
                stringResource(R.string.confirm_contact_check),
                Modifier.sensitiveData(),
            )
        is RequestTerms.ClaimConfirmation -> {
            Text(
                stringResource(R.string.confirm_claim),
                Modifier.sensitiveData(),
            )
            DialogTerm(
                stringResource(R.string.terms_amount),
                terms.amount,
                amount = true,
                spokenValue = spokenAmount(terms.amount, terms.currencyCode, currentLocale()),
            )
            DialogTerm(stringResource(R.string.terms_payee), terms.payeeName)
            DialogTerm(stringResource(R.string.terms_account), terms.account)
            DialogTerm(stringResource(R.string.terms_purpose), terms.purpose)
        }
    }
}

@Composable
internal fun RequestIdentity(model: ReviewModel) {
    val id = model.request.requesterFingerprint
    if (id == null) {
        DialogTerm(stringResource(R.string.request_origin), model.request.requester)
    }
    DialogTerm(stringResource(R.string.device_reported), model.contact.deviceName)
    if (id != null) DialogTerm(stringResource(R.string.device_fingerprint), id)
}

/**
 * One term in the dialog: the title, then the full value. TalkBack reads them together. TalkBack
 * reads [spokenValue] in place of the value, if it is not null, as on the review screen: an amount
 * with the name of its currency (docs/DESIGN.md §7).
 */
@Composable
internal fun DialogTerm(
    title: String,
    value: String,
    amount: Boolean = false,
    spokenValue: String? = null,
) {
    Column(Modifier.semantics(mergeDescendants = true) {}.sensitiveData()) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text(
            value,
            modifier =
                if (spokenValue == null) Modifier
                else Modifier.semantics { contentDescription = spokenValue },
            style =
                (if (amount) MaterialTheme.typography.headlineSmall
                    else MaterialTheme.typography.bodyLarge)
                    .copy(fontFeatureSettings = TABULAR_FIGURES),
        )
    }
}

/** True while the step is visible: its window has the focus and the screen is resumed. */
@Composable
private fun rememberStepVisible(): Boolean {
    val focused = LocalWindowInfo.current.isWindowFocused
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return focused && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
}

/**
 * True when [visible] has been true for [INPUT_PROTECTION_MILLIS]. Each time the step becomes
 * visible again, the protection starts again. When it ends, nothing else happens: no timer selects
 * a decision, and the screen shows no countdown (docs/DESIGN.md §5.2.2).
 */
@Composable
internal fun rememberInputReady(visible: Boolean): Boolean {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        ready = false
        if (visible) {
            delay(INPUT_PROTECTION_MILLIS)
            ready = true
        }
    }
    return ready && visible
}

/** The activity window cannot protect the separate window of a Compose dialog. */
@Composable
internal fun ProtectWindow() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { window?.protect() }
}

private fun Window.protect() {
    addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    setHideOverlayWindows(true)
    decorView.filterTouchesWhenObscured = true
    decorView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
}
