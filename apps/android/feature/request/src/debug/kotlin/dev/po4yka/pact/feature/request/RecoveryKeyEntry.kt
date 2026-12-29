// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.fillableData
import androidx.compose.ui.semantics.inputText
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.designsystem.sensitiveData

private const val ROWS = 4
private const val ROW_LENGTH = 16
private const val KEY_LENGTH = ROWS * ROW_LENGTH

private fun invalidCharacter(text: CharSequence): Int? =
    text.indexOfFirst { it !in '0'..'9' && it !in 'a'..'f' }.takeIf { it >= 0 }

internal sealed interface KeyIssue {
    /** The [position] in the row, from 1. */
    data class Character(val position: Int) : KeyIssue

    data object RowTooLong : KeyIssue

    data object KeyTooLong : KeyIssue
}

/** The recovery key that the user enters in the four rows of the written key. */
@Stable
internal class RecoveryKeyDraft {
    val rows = List(ROWS) { TextFieldState() }

    /** The row that the user changed last, until the focus follows. */
    var edited by mutableStateOf<Int?>(null)

    val key: String
        get() = rows.joinToString("") { it.text }

    val complete: Boolean
        get() = rows.indices.all(::full)

    private fun full(row: Int) = rows[row].text.length == ROW_LENGTH && issue(row) == null

    fun issue(row: Int): KeyIssue? {
        val text = rows[row].text
        val invalid = invalidCharacter(text)
        return when {
            invalid != null -> KeyIssue.Character(invalid + 1)
            text.length <= ROW_LENGTH -> null
            key.length > KEY_LENGTH -> KeyIssue.KeyTooLong
            else -> KeyIssue.RowTooLong
        }
    }

    /** The first row after a full [row] that needs more characters. */
    fun next(row: Int): Int? =
        if (!full(row)) null
        else (row + 1 until ROWS).firstOrNull { rows[it].text.length < ROW_LENGTH }

    /**
     * Keeps the text of [row] without spaces. A pasted key fills all rows, also after typed
     * characters. A long part continues in the next rows only if they are empty and its first row
     * is valid.
     */
    fun input(row: Int) = InputTransformation {
        removeSpaces()
        if (asCharSequence().contentEquals(rows[row].text)) return@InputTransformation
        edited = row
        val entry = pastedKey(rows[row].text) ?: asCharSequence().toString()
        if (entry.length >= KEY_LENGTH) spread(entry, first = 0, row)
        else if (entry.length > ROW_LENGTH && continues(entry, row)) spread(entry, first = row, row)
    }

    private fun TextFieldBuffer.removeSpaces() {
        for (index in length - 1 downTo 0) {
            if (charAt(index).isWhitespace()) delete(index, index + 1)
        }
    }

    private fun continues(entry: String, row: Int): Boolean =
        invalidCharacter(entry.take(ROW_LENGTH)) == null &&
            (row + 1 until ROWS).all { rows[it].text.isEmpty() }

    /** Puts [entry] in the rows from [first]. This buffer holds the text of [row]. */
    private fun TextFieldBuffer.spread(entry: String, first: Int, row: Int) {
        for (index in first until ROWS) {
            val rest = entry.drop((index - first) * ROW_LENGTH)
            val part = if (index == ROWS - 1) rest else rest.take(ROW_LENGTH)
            if (index == row) replace(0, length, part)
            else rows[index].setTextAndPlaceCursorAtEnd(part)
        }
    }

    /** The key alone, when the user pasted it after the characters of [typed]. */
    private fun TextFieldBuffer.pastedKey(typed: CharSequence): String? =
        asCharSequence()
            .takeIf { it.length == typed.length + KEY_LENGTH && it.startsWith(typed) }
            ?.drop(typed.length)
            ?.toString()
}

/** Four hidden rows. A full row moves the focus to the next row that needs characters. */
@Composable
internal fun RecoveryKeyEntry(draft: RecoveryKeyDraft) {
    val focus = remember(draft) { draft.rows.map { FocusRequester() } }
    LaunchedEffect(draft.edited) {
        draft.edited?.let(draft::next)?.let { focus[it].requestFocus() }
        draft.edited = null
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        draft.rows.indices.forEach { KeyRow(draft, it, Modifier.focusRequester(focus[it])) }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                stringResource(R.string.archive_digits, draft.key.length),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.key_no_numbers),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun KeyRow(draft: RecoveryKeyDraft, row: Int, modifier: Modifier) {
    val count = draft.rows[row].text.length
    val spokenCount = stringResource(R.string.key_row_count, count)
    val problem = draft.issue(row)?.let { issueText(it, row + 1) }
    Column {
        OutlinedSecureTextField(
            state = draft.rows[row],
            modifier = modifier.fillMaxWidth().hiddenKey(count, problem),
            textStyle = MaterialTheme.typography.titleLarge,
            label = { Text(stringResource(DesignR.string.code_row, (row + 1).toString())) },
            trailingIcon = {
                Text(
                    "$count/$ROW_LENGTH",
                    Modifier.padding(end = 16.dp).semantics { contentDescription = spokenCount },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            isError = problem != null,
            inputTransformation = remember(draft, row) { draft.input(row) },
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )
        problem?.let {
            Text(
                it,
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** The text field gives its real text to accessibility services and to autofill. */
private fun Modifier.hiddenKey(count: Int, problem: String?): Modifier =
    sensitiveData().semantics {
        val hidden = AnnotatedString("\u2022".repeat(count))
        editableText = hidden
        inputText = hidden
        FillableData.createFromText(hidden)?.let { fillableData = it }
        problem?.let { error(it) }
    }

@Composable
private fun issueText(issue: KeyIssue, row: Int): String =
    when (issue) {
        is KeyIssue.Character -> stringResource(R.string.key_row_invalid, row, issue.position)
        KeyIssue.RowTooLong -> stringResource(R.string.key_row_long, row)
        KeyIssue.KeyTooLong -> stringResource(R.string.archive_extra)
    }
