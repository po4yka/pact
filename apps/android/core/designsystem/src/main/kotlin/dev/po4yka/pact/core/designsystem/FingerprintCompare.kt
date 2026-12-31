// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import android.content.ClipboardManager
import android.icu.text.ListFormatter
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isSensitiveData
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import java.util.Locale

private const val FULL_CODE = 64
private const val HEX_DIGITS = "0123456789abcdef"

/** The saved fingerprint of a contact next to a full code that the user pasted. */
internal class FingerprintComparison(saved: String, pasted: String) {
    val saved: List<String> = fingerprintRows(saved.lowercase())
    val pasted: List<String> = fingerprintRows(pasted.lowercase())

    /** The numbers of the rows that are not equal. */
    val differentRows: List<Int> =
        this.saved.indices.filter { this.saved[it] != this.pasted[it] }.map { it + 1 }
}

/** The result of one paste. Two pastes are never equal, so the screen shows each one again. */
internal sealed interface PastedFingerprint {
    class Compared(val comparison: FingerprintComparison) : PastedFingerprint

    class NotFullCode : PastedFingerprint

    /** The clip is a copy that Pact made, so a comparison would always match. */
    class CopiedFromPact : PastedFingerprint
}

/** Spaces, line breaks and the case of [text] do not count. */
internal fun compareFingerprint(saved: String, text: String): PastedFingerprint {
    val code = fingerprintCode(text).lowercase()
    val full = code.length == FULL_CODE && code.all { it in HEX_DIGITS }
    return if (full) PastedFingerprint.Compared(FingerprintComparison(saved, code))
    else PastedFingerprint.NotFullCode()
}

/** The call reads the clipboard, so it runs only on a user tap. It does not read a copy of Pact. */
internal fun ClipboardManager.compareFingerprint(saved: String): PastedFingerprint {
    if (primaryClipDescription.isFingerprintClip()) return PastedFingerprint.CopiedFromPact()
    val text = primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
    return compareFingerprint(saved, text?.toString().orEmpty())
}

/** What the user did in one open sheet. It never changes the contact. */
internal class OpenFingerprint(val fingerprint: String) {
    /** The number of the row where the user reads. It is only a memory aid. */
    var marked: Int? by mutableStateOf(null)
    /** The position in the sheet, for the return from a comparison. */
    val scroll: ScrollState = ScrollState(0)
    var pasted: PastedFingerprint? by mutableStateOf(null)
        private set

    var showsComparison: Boolean by mutableStateOf(false)
        private set

    fun compare(clipboard: ClipboardManager) {
        val result = clipboard.compareFingerprint(fingerprint)
        pasted = result
        if (result is PastedFingerprint.Compared) showsComparison = true
    }

    fun closeComparison() {
        showsComparison = false
        pasted = null
    }
}

/**
 * The result of a comparison. It never changes the status of the contact, and a match does not use
 * [StatusRole.Verified], because another person can change a code in a message (docs/DESIGN.md §4).
 * The back action opens the fingerprint again. TalkBack reads the result as the title of a new
 * pane, because it does not read a live region that appears together with its text.
 */
@Composable
internal fun FingerprintComparisonContent(
    open: OpenFingerprint,
    content: @Composable ColumnScope.() -> Unit,
) {
    PactBackHandler(true, onProgress = {}, onCancel = {}, onBack = open::closeComparison)
    val comparison = (open.pasted as? PastedFingerprint.Compared)?.comparison
    val status = comparison?.status()
    key(comparison) {
        FingerprintSheetColumn(
            stringResource(R.string.fingerprint_compare_title),
            content,
            if (status == null) Modifier
            else Modifier.semantics { paneTitle = "${status.label}. ${status.detail}" },
        ) {
            if (comparison != null && status != null) {
                StatusView(status, Modifier.fillMaxWidth())
                FingerprintCard(comparison.saved.first()) { inline, groups ->
                    comparison.saved.forEachIndexed { index, saved ->
                        val pasted = comparison.pasted[index]
                        if (saved == pasted) {
                            val dimmed = comparison.differentRows.isNotEmpty()
                            EqualRow(index + 1, inline) {
                                ComparedCode(saved, saved, groups, dimmed)
                            }
                        } else DifferentRow(index + 1, saved, pasted, groups)
                    }
                }
            }
            Box(Modifier.padding(bottom = 16.dp)) {
                ComparePaste(open, stringResource(R.string.fingerprint_compare_again))
            }
        }
    }
}

@Composable
private fun FingerprintComparison.status(): StatusContent {
    if (differentRows.isEmpty()) {
        return StatusContent(
            StatusRole.Neutral,
            StatusSymbol.Equal,
            stringResource(R.string.fingerprint_codes_match),
            stringResource(R.string.fingerprint_codes_match_detail),
        )
    }
    val locale = Locale.forLanguageTag(stringResource(R.string.text_locale))
    val rows = ListFormatter.getInstance(locale).format(differentRows.map(Int::toString))
    return StatusContent(
        StatusRole.Rejected,
        StatusSymbol.Warning,
        stringResource(R.string.fingerprint_codes_different),
        stringResource(R.string.fingerprint_codes_different_detail, rows),
    )
}

/** The paste action of a comparison, with the problem of the last paste below it. */
@Composable
internal fun ComparePaste(open: OpenFingerprint, title: String) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { open.compare(clipboard) }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.symbol_content_paste), contentDescription = null)
                Text(title, style = MaterialTheme.typography.bodyLarge)
            }
            when (val pasted = open.pasted) {
                is PastedFingerprint.NotFullCode ->
                    key(pasted) { PasteProblem(stringResource(R.string.fingerprint_not_full)) }
                is PastedFingerprint.CopiedFromPact ->
                    key(pasted) { PasteProblem(stringResource(R.string.fingerprint_own_copy)) }
                is PastedFingerprint.Compared,
                null -> Unit
            }
        }
    }
}

@Composable
private fun PasteProblem(problem: String) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(view) { view.bringIntoView() }
    Row(
        Modifier.bringIntoViewRequester(view)
            .semantics(mergeDescendants = true) { paneTitle = problem }
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val color = MaterialTheme.colorScheme.error
        Icon(painterResource(R.drawable.symbol_warning), contentDescription = null, tint = color)
        Text(problem, color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

/** An equal row shows the code one time. */
@Composable
private fun EqualRow(number: Int, inline: Boolean, content: @Composable () -> Unit) {
    val label = stringResource(R.string.fingerprint_row_equal, number.toString())
    Column(Modifier.semantics(mergeDescendants = true) { isSensitiveData = true }) {
        Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            ComparedNumber(number, marked = false, label)
            Box(Modifier.weight(1f)) { if (inline) content() }
            Box(Modifier.width(COPY_WIDTH), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.symbol_check), null, Modifier.size(20.dp))
            }
        }
        if (!inline) Box(BELOW_NUMBER) { content() }
    }
}

@Composable
private fun DifferentRow(number: Int, saved: String, pasted: String, groups: Int) {
    val label = stringResource(R.string.fingerprint_row_different, number.toString())
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Row(
            Modifier.heightIn(min = 56.dp).semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComparedNumber(number, marked = true, label)
            Text(
                label,
                Modifier.clearAndSetSemantics {}.padding(end = ROW_PADDING),
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Column(BELOW_NUMBER, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CodeVersion(stringResource(R.string.fingerprint_saved_version)) {
                ComparedCode(saved, pasted, groups, dimmed = false)
            }
            CodeVersion(stringResource(R.string.fingerprint_pasted_version)) {
                ComparedCode(pasted, saved, groups, dimmed = false)
            }
        }
    }
}

@Composable
private fun ComparedNumber(number: Int, marked: Boolean, label: String) {
    Box(
        Modifier.width(NUMBER_WIDTH).clearAndSetSemantics { text = AnnotatedString(label) },
        contentAlignment = Alignment.Center,
    ) {
        RowBadge(number, marked)
    }
}

@Composable
private fun CodeVersion(title: String, content: @Composable () -> Unit) {
    Column(Modifier.semantics(mergeDescendants = true) { isSensitiveData = true }) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        content()
    }
}

/**
 * The groups that differ from [other] have a line below them and a background, not only a color.
 */
@Composable
private fun ComparedCode(code: String, other: String, groups: Int, dimmed: Boolean) {
    val colors = MaterialTheme.colorScheme
    val different =
        SpanStyle(background = colors.outlineVariant, textDecoration = TextDecoration.Underline)
    val lines = fingerprintLines(code, groups)
    val others = fingerprintLines(other, groups).split(' ', '\n')
    Text(
        buildAnnotatedString {
            var start = 0
            lines.split(' ', '\n').forEachIndexed { index, group ->
                if (index > 0) append(lines[start - 1])
                if (group == others[index]) append(group)
                else withStyle(different) { append(group) }
                start += group.length + 1
            }
        },
        Modifier.clearAndSetSemantics {
            text = spokenFingerprint(code)
            isSensitiveData = true
        },
        color = if (dimmed) colors.onSurfaceVariant else colors.onSurface,
        style = fingerprintStyle(large = true),
    )
}

private val BELOW_NUMBER = Modifier.padding(start = ROW_PADDING, end = ROW_PADDING, bottom = 12.dp)
