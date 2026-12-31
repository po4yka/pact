// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.FactHeadline
import dev.po4yka.pact.core.designsystem.ResultFactItem
import dev.po4yka.pact.core.designsystem.SectionTitle
import dev.po4yka.pact.core.designsystem.StatusContent
import dev.po4yka.pact.core.designsystem.StatusRole
import dev.po4yka.pact.core.designsystem.TermsRow
import dev.po4yka.pact.core.designsystem.TermsValueStyle
import dev.po4yka.pact.core.designsystem.sensitiveData
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.FactStatus
import dev.po4yka.pact.core.ffi.FactSubject
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.RequestTerms
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.ResultFact
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * The result of a response (docs/DESIGN.md §5.3): the fact that the Rust core names as the
 * headline, then each fact in the order of docs/ARCHITECTURE.md §16.5.
 *
 * The screen has no banner, no success symbol, and no animation (docs/DESIGN.md §2.5). Green shows
 * only in the status view of a confirmed fact. When [haptics] is true, the screen plays one system
 * feedback pattern for the result (docs/DESIGN.md §2.5).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    result: ResponseResult,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    haptics: Boolean = true,
    remote: String? = null,
    contact: SavedContact? = null,
    kind: RequestKind? = null,
    terms: RequestTerms? = null,
) {
    val facts = result.facts.map { it.content(terms) }.toImmutableList()
    val headline = result.headline?.let { facts.getOrNull(it) }
    val answer = result.verifiedAnswer()
    val decision = answer?.content(terms)
    ResultFeedback(result, facts, haptics)
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.result_title)) },
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(
                            painterResource(R.drawable.request_close),
                            contentDescription = stringResource(R.string.result_close),
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (remote != null)
                item {
                    SectionTitle(stringResource(R.string.remote_status, remoteMethodLabel(remote)))
                }
            answerSummary(headline, decision, result.advice)
            if (contact != null) answeredRequest(contact, kind, terms)
            item { SectionTitle(stringResource(R.string.result_facts_title)) }
            items(facts) { ResultFactItem(it) }
        }
    }
}

/** The headline fact, the signed answer and the advice after an answer against. */
private fun LazyListScope.answerSummary(
    headline: StatusContent?,
    decision: StatusContent?,
    advice: Int?,
) {
    if (headline != null) {
        item { FactHeadline(headline) }
    }
    if (decision != null) {
        item {
            Text(
                decision.label,
                Modifier.padding(16.dp).semantics { heading() }.sensitiveData(),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
    }
    if (advice != null) {
        item { Paragraph(stringResource(advice)) }
    }
}

private val ResponseResult.advice: Int?
    get() =
        when {
            decision != Decision.Decline -> null
            isOpinion -> R.string.opinion_advice
            else -> R.string.result_declined_advice
        }

/** An old answer must not look like the answer to a different request. */
private fun LazyListScope.answeredRequest(
    contact: SavedContact,
    kind: RequestKind?,
    terms: RequestTerms?,
) {
    item { SectionTitle(stringResource(R.string.result_request_title)) }
    contact.localAlias?.let { alias ->
        item { TermsRow(stringResource(R.string.alias_name), alias) }
    }
    item { TermsRow(stringResource(R.string.device_reported), contact.name) }
    item {
        TermsRow(
            stringResource(R.string.device_fingerprint),
            contact.deviceId,
            style = TermsValueStyle.Fingerprint,
        )
    }
    if (kind == RequestKind.ContactCheck) item { Paragraph(stringResource(R.string.history_check)) }
    terms?.let { terms(it) }
}

private val ResponseResult.isOpinion: Boolean
    get() = facts.any { (it.subject as? FactSubject.Meaning)?.kind == RequestKind.PaymentOpinion }

internal fun ResponseResult.verifiedAnswer(): ResultFact? {
    val answer = decision
    val hasWarning = facts.any {
        it.status == FactStatus.Failed || it.status == FactStatus.NeedsAttention
    }
    if (answer == null || headline != null || hasWarning) return null
    return facts.firstOrNull { fact ->
        fact.status == FactStatus.Confirmed &&
            (fact.subject as? FactSubject.Meaning)?.decision == answer
    }
}

/**
 * One system feedback pattern when the result appears (docs/DESIGN.md §2.5): `CONFIRM` only when no
 * fact is `attention` or `rejected` and the contact did not decline, else `REJECT`. An opinion
 * without an objection is no permission and plays nothing. Pact adds no custom pattern, and the
 * vault preference can turn the feedback off.
 */
@Composable
private fun ResultFeedback(
    result: ResponseResult,
    facts: ImmutableList<StatusContent>,
    enabled: Boolean,
) {
    val view = LocalView.current
    val success =
        result.decision == Decision.Approve &&
            facts.none { it.role == StatusRole.Attention || it.role == StatusRole.Rejected }
    LaunchedEffect(result) {
        if (enabled && !(success && result.isOpinion)) {
            view.performHapticFeedback(
                if (success) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT,
            )
        }
    }
}
