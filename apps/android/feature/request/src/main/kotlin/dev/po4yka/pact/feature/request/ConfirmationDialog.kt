// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import dev.po4yka.pact.core.designsystem.FingerprintBlock
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.PaneAlertDialog
import dev.po4yka.pact.core.designsystem.ProtectDialogWindow
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.designsystem.textLocale
import dev.po4yka.pact.core.ffi.Consent
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.RequestTerms
import kotlinx.coroutines.delay

/** The time in which the approve action of the confirmation step ignores input. */
internal const val INPUT_PROTECTION_MILLIS: Long = 1_000L

/**
 * The confirmation step of an approval (docs/DESIGN.md §5.2, §9.3): a [PaneAlertDialog] that
 * repeats the decision, the intent type, and the critical terms of the same [ReviewModel], with the
 * approve action and "Cancel".
 *
 * The dialog window has `FLAG_SECURE`, hides overlay windows, and ignores touches that another
 * window covers (docs/ARCHITECTURE.md §14.9). The approve action has the input protection of
 * docs/DESIGN.md §5.2.2.
 */
@Composable
internal fun ConfirmationDialog(
    model: ReviewModel,
    approve: () -> Unit,
    cancel: () -> Unit,
    withoutBiometricKey: Boolean = false,
) {
    val request = model.request
    val claim = request.terms as? RequestTerms.ClaimConfirmation
    PaneAlertDialog(
        onDismissRequest = cancel,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = {
            Text(
                stringResource(
                    when {
                        request.terms is RequestTerms.PaymentOpinion -> R.string.opinion_title
                        claim == null -> R.string.confirm_title
                        else -> R.string.confirm_question
                    },
                ),
            )
        },
        text = {
            val scroll = rememberScrollState()
            Column(
                Modifier.termsScrollIndicator(scroll, MaterialTheme.colorScheme.outline)
                    .verticalScroll(scroll)
                    .padding(end = 8.dp)
                    .sensitiveData(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConfirmationTerms(model)
                ConfirmationNotes(withoutBiometricKey, request.authorizationPrompts)
            }
        },
        confirmButton = {
            ProtectWindow()
            DecisionButton(
                if (claim == null) request.decisionLabel(Decision.Approve)
                else stringResource(R.string.confirm_requested, claim.amount),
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

/** Keep the scroll position visible while the decision buttons stay fixed. */
private fun Modifier.termsScrollIndicator(scroll: ScrollState, color: Color): Modifier =
    drawWithContent {
        drawContent()
        val range = scroll.maxValue
        if (range <= 0 || range == Int.MAX_VALUE || size.height <= 0f) return@drawWithContent
        val length =
            (size.height * size.height / (size.height + range))
                .coerceAtLeast(20.dp.toPx())
                .coerceAtMost(size.height)
        val top = (size.height - length) * scroll.value / range
        val width = 3.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Rtl) width / 2 else size.width - width / 2
        drawLine(
            color,
            Offset(x, top + width / 2),
            Offset(x, top + length - width / 2),
            strokeWidth = width,
            cap = StrokeCap.Round,
        )
    }

/** What the user learns before the decision, apart from the terms. */
@Composable
private fun ConfirmationNotes(withoutBiometricKey: Boolean, prompts: Int) {
    if (withoutBiometricKey) {
        Text(stringResource(R.string.approve_without_biometric_key_warning))
    }
    if (prompts == TWO_PROMPTS) {
        Text(stringResource(R.string.prompts_two))
    }
}

@Composable
private fun ConfirmationTerms(model: ReviewModel) {
    val request = model.request
    val claim = request.terms as? RequestTerms.ClaimConfirmation
    if (claim != null) {
        DialogTerm(stringResource(R.string.terms_payee), claim.payeeName)
    }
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
            Text(
                deadlineText(
                    request.freshness,
                    request.expiresAt,
                    rememberMinuteNow(request.expiresAt),
                ),
            )
            DialogTerm(
                stringResource(R.string.terms_amount),
                terms.amount,
                amount = true,
                spokenValue = spokenAmount(terms.amount, terms.currencyCode, textLocale()),
            )
            DialogTerm(stringResource(R.string.terms_account), terms.account)
            DialogTerm(stringResource(R.string.terms_purpose), terms.purpose)
        }
        is RequestTerms.DetailsConfirmation,
        is RequestTerms.PaymentOpinion -> OpenConfirmationTerms(terms)
    }
}

@Composable
internal fun RequestIdentity(model: ReviewModel) {
    val id = model.request.requesterFingerprint
    model.contact.localAlias?.let { DialogTerm(stringResource(R.string.alias_name), it) }
    if (id == null) {
        DialogTerm(stringResource(R.string.request_origin), model.request.requester)
    }
    DialogTerm(stringResource(R.string.device_reported), model.contact.deviceName)
    if (id != null) FingerprintBlock(stringResource(R.string.device_fingerprint), id)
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
                if (spokenValue == null) Modifier.sensitiveData()
                else Modifier.sensitiveData().semantics { contentDescription = spokenValue },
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
    val size = LocalWindowInfo.current.containerSize
    val fold = PactTheme.windowFold
    var ready by remember(visible, size, fold) { mutableStateOf(false) }
    LaunchedEffect(visible, size, fold) {
        ready = false
        if (visible) {
            delay(INPUT_PROTECTION_MILLIS)
            ready = true
        }
    }
    return ready && visible
}

@Composable internal fun ProtectWindow() = ProtectDialogWindow()
