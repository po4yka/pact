// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import dev.po4yka.pact.core.designsystem.SplitDisc
import kotlin.random.Random
import kotlinx.serialization.Serializable

@Serializable data object ContactsKey : NavKey

@Serializable data object RequestsKey : NavKey

@Composable
private fun Practice(
    @StringRes title: Int,
    @StringRes notice: Int,
    step: Any?,
    content: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(step) { scroll.scrollTo(0) }
    Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(scroll).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SplitDisc(0, Modifier.size(56.dp))
                    Column {
                        Text(
                            stringResource(R.string.practice),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            stringResource(title),
                            Modifier.semantics { heading() },
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                }
                Text(stringResource(notice), style = MaterialTheme.typography.bodyMedium)
                content()
            }
        }
    }
}

private enum class Lesson(
    @StringRes val example: Int,
    @StringRes val answer: Int,
    @StringRes val reason: Int,
) {
    DECLINE(R.string.request_decline, R.string.declined, R.string.request_decline_why),
    EXPIRED(R.string.request_expired, R.string.expired, R.string.request_expired_why),
    INVALID(R.string.request_invalid, R.string.invalid, R.string.request_invalid_why),
    UNKNOWN(R.string.request_unknown, R.string.unknown, R.string.request_unknown_why),
    APPROVE(R.string.request_approve, R.string.approved, R.string.request_approve_why),
}

@Composable
internal fun RequestPractice() {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var choice by rememberSaveable { mutableStateOf<Lesson?>(null) }
    val current = Lesson.entries[index]
    Practice(R.string.request_lesson, R.string.request_notice, index to choice) {
        RequestExample(index, current)
        if (choice == null) {
            Text(stringResource(R.string.request_question), Modifier.semantics { heading() })
            for (answer in
                listOf(
                    Lesson.APPROVE,
                    Lesson.DECLINE,
                    Lesson.INVALID,
                    Lesson.EXPIRED,
                    Lesson.UNKNOWN,
                )) {
                OutlinedButton(
                    onClick = { choice = answer },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(answer.answer))
                }
            }
        } else {
            Feedback(
                choice == current,
                stringResource(current.answer),
                stringResource(current.reason),
            )
            val next = (index + 1) % Lesson.entries.size
            Button(
                onClick = {
                    choice = null
                    index = next
                },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(if (next == 0) R.string.lesson_reset else R.string.lesson_next))
            }
        }
    }
}

@Composable
private fun RequestExample(index: Int, current: Lesson) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.lesson_count, index + 1, Lesson.entries.size),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(stringResource(current.example), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Feedback(correct: Boolean, conclusion: String, details: String) {
    Column(
        Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(if (correct) R.string.lesson_correct else R.string.lesson_review))
        Text(conclusion, style = MaterialTheme.typography.titleMedium)
        if (details.isNotEmpty()) Text(details)
    }
}

private const val CODE_ROWS = 4
private const val GROUP_DIGITS = 4
private const val BITS_PER_DIGIT = 4
private const val HEX_RADIX = 1 shl BITS_PER_DIGIT

/** Short random samples for reading practice. No code is used for pairing. */
internal class CodeExercise(
    val difference: Int? = if (Random.nextBoolean()) Random.nextInt(1, CODE_ROWS + 1) else null,
) {
    val rows =
        (1..CODE_ROWS).map { number ->
            val value = Random.nextInt(1 shl (GROUP_DIGITS * BITS_PER_DIGIT))
            val second =
                if (number == difference)
                    value xor (1 shl (BITS_PER_DIGIT * Random.nextInt(GROUP_DIGITS)))
                else value
            value.hexGroup() to second.hexGroup()
        }

    private fun Int.hexGroup() = toString(HEX_RADIX).uppercase().padStart(GROUP_DIGITS, '0')
}

@Composable
internal fun ContactPractice() {
    var exercise by remember { mutableStateOf(CodeExercise()) }
    var correct by remember { mutableStateOf<Boolean?>(null) }
    val difference = exercise.difference
    Practice(R.string.contact_lesson, R.string.contact_notice, exercise to correct) {
        if (correct == null) {
            Text(
                stringResource(R.string.contact_instruction),
                style = MaterialTheme.typography.titleMedium,
            )
        } else {
            ContactFeedback(correct == true, difference) {
                exercise = CodeExercise()
                correct = null
            }
        }
        exercise.rows.forEachIndexed { index, row ->
            val number = index + 1
            if (correct == null) {
                FilledTonalButton(
                    onClick = { correct = difference == number },
                    shape = MaterialTheme.shapes.medium,
                ) {
                    CodeRow(number, row)
                }
            } else {
                RevealedCodeRow(number, row, changed = number == difference)
            }
        }
        if (correct == null) {
            OutlinedButton(
                onClick = { correct = difference == null },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.contact_same))
            }
        }
    }
}

@Composable
private fun ContactFeedback(correct: Boolean, difference: Int?, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Feedback(
            correct,
            if (difference == null) stringResource(R.string.contact_equal)
            else stringResource(R.string.contact_difference, difference),
            if (difference == null) "" else stringResource(R.string.contact_explain),
        )
        Button(onClick = onRetry, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.contact_retry))
        }
    }
}

@Composable
private fun RevealedCodeRow(number: Int, row: Pair<String, String>, changed: Boolean) {
    val color =
        if (changed) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainer
    Surface(shape = MaterialTheme.shapes.medium, color = color) {
        Box(Modifier.padding(16.dp)) { CodeRow(number, row) }
    }
}

@Composable
private fun CodeRow(number: Int, pair: Pair<String, String>) {
    val label = stringResource(R.string.contact_row, number)
    val reading =
        listOf(pair.first, pair.second).joinToString(", ") { it.toList().joinToString(" ") }
    BoxWithConstraints(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clearAndSetSemantics {
            contentDescription = "$label, $reading"
        },
    ) {
        val fontScale = LocalDensity.current.fontScale
        if (maxWidth < 224.dp * fontScale) {
            Column {
                Text(label)
                Text(pair.first, fontFamily = FontFamily.Monospace)
                Text(pair.second, fontFamily = FontFamily.Monospace)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().align(Alignment.Center),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label)
                Text(
                    pair.first,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    pair.second,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}
