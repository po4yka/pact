// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import dev.po4yka.pact.core.designsystem.rememberEmphasis
import kotlin.random.Random
import kotlinx.serialization.Serializable

@Serializable data object ContactsKey : NavKey

@Serializable data object CodesKey : NavKey

@Serializable data object RequestsKey : NavKey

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

/** The order of the answers. iOS uses the same order. */
private val answerOrder =
    listOf(Lesson.APPROVE, Lesson.DECLINE, Lesson.INVALID, Lesson.EXPIRED, Lesson.UNKNOWN)

@Composable
fun RequestPractice(content: (@Composable () -> Unit)? = null) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var choice by rememberSaveable { mutableStateOf<Lesson?>(null) }
    val current = Lesson.entries[index]
    val accent = rememberEmphasis(choice != null)
    Practice(
        R.string.requests_title,
        R.string.request_lesson,
        R.string.request_notice,
        answered = choice != null,
    ) { summary ->
        content?.invoke()
        RequestExample(index, current)
        val chosen = choice
        if (chosen == null) {
            RequestChoices { if (choice == null) choice = it }
        } else {
            val next = (index + 1) % Lesson.entries.size
            FeedbackGroup(
                AnswerResult(
                    chosen = stringResource(chosen.answer),
                    right = stringResource(current.answer),
                    correct = chosen == current,
                ),
                summary = summary,
                action = if (next == 0) R.string.lesson_reset else R.string.lesson_next,
                onAction = {
                    choice = null
                    index = next
                },
            ) {
                RequestReason(current, accent)
            }
        }
    }
}

@Composable
private fun RequestChoices(onChoose: (Lesson) -> Unit) {
    PracticeGroup {
        answerOrder.forEachIndexed { position, answer ->
            if (position > 0) ChoiceDivider()
            ChoiceRow(onClick = { onChoose(answer) }) {
                Text(stringResource(answer.answer))
            }
        }
    }
}

@Composable
private fun RequestReason(current: Lesson, accent: State<Float>) {
    val ink = MaterialTheme.colorScheme.outline
    FeedbackText(
        stringResource(current.reason),
        Modifier.drawBehind {
                val inset = 1.5.dp.toPx()
                val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset
                drawLine(
                    ink,
                    Offset(x, inset),
                    Offset(x, size.height - inset),
                    strokeWidth = 2 * inset,
                    cap = StrokeCap.Round,
                    alpha = accent.value,
                )
            }
            .padding(start = 12.dp),
    )
}

@Composable
private fun RequestExample(index: Int, current: Lesson) {
    PracticeGroup {
        Column(
            Modifier.padding(16.dp).semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.lesson_count, index + 1, Lesson.entries.size),
                style = MaterialTheme.typography.labelLarge,
            )
            Text(stringResource(current.example), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.request_question),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

private const val CODE_ROWS = 4
private const val GROUP_DIGITS = 4
private const val BITS_PER_DIGIT = 4
private const val HEX_RADIX = 1 shl BITS_PER_DIGIT

/** Short random samples for reading practice. No code is used for pairing. */
internal class CodeExercise(
    val difference: Int? = if (Random.nextBoolean()) Random.nextInt(1, CODE_ROWS + 1) else null,
    val rows: List<Pair<String, String>> = randomRows(difference),
) {
    private companion object {
        fun randomRows(difference: Int?): List<Pair<String, String>> =
            (1..CODE_ROWS).map { number ->
                val value = Random.nextInt(1 shl (GROUP_DIGITS * BITS_PER_DIGIT))
                val second =
                    if (number == difference)
                        value xor (1 shl (BITS_PER_DIGIT * Random.nextInt(GROUP_DIGITS)))
                    else value
                value.hexGroup() to second.hexGroup()
            }

        fun Int.hexGroup() = toString(HEX_RADIX).uppercase().padStart(GROUP_DIGITS, '0')
    }
}

/** The answer "All rows match" in the code exercise. A row answer is its number, from 1. */
private const val ALL_MATCH = 0

/** Keeps the codes and the answer through a configuration change, as `@State` does on iOS. */
private val exerciseSaver =
    listSaver<CodeExercise, String>(
        save = { exercise ->
            listOf((exercise.difference ?: ALL_MATCH).toString()) +
                exercise.rows.flatMap { listOf(it.first, it.second) }
        },
        restore = { saved ->
            CodeExercise(
                difference = saved[0].toInt().takeIf { it != ALL_MATCH },
                rows = saved.drop(1).chunked(2) { it[0] to it[1] },
            )
        },
    )

@Composable
internal fun ContactPractice(newExercise: () -> CodeExercise = { CodeExercise() }) {
    var exercise by rememberSaveable(stateSaver = exerciseSaver) { mutableStateOf(newExercise()) }
    var chosen by rememberSaveable { mutableStateOf<Int?>(null) }
    val accent = rememberEmphasis(chosen != null)
    Practice(
        R.string.contacts_title,
        R.string.contact_lesson,
        R.string.contact_notice,
        answered = chosen != null,
    ) { summary ->
        val answer = chosen
        Text(
            stringResource(R.string.contact_instruction),
            style = MaterialTheme.typography.titleMedium,
        )
        CodeChoices(exercise, answer, accent) { if (chosen == null) chosen = it }
        if (answer != null) {
            FeedbackGroup(
                AnswerResult(
                    chosen = codeAnswer(answer),
                    right = codeAnswer(exercise.difference ?: ALL_MATCH),
                    correct = answer == (exercise.difference ?: ALL_MATCH),
                ),
                summary = summary,
                action = R.string.contact_retry,
                onAction = {
                    exercise = newExercise()
                    chosen = null
                },
            ) {
                CodeDetails(exercise.difference)
            }
        }
    }
}

/** The code rows and "All rows match". They are buttons until the user answers. */
@Composable
private fun CodeChoices(
    exercise: CodeExercise,
    answer: Int?,
    accent: State<Float>,
    onChoose: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    PracticeGroup {
        exercise.rows.forEachIndexed { index, row ->
            val number = index + 1
            if (index > 0) ChoiceDivider()
            ChoiceRow(
                onClick = if (answer == null) ({ onChoose(number) }) else null,
                modifier =
                    if (answer != null && number == exercise.difference)
                        Modifier.drawBehind {
                            drawRect(
                                practiceHighlight(
                                    colors.surfaceContainer,
                                    colors.secondaryContainer,
                                    accent.value,
                                ),
                            )
                        }
                    else Modifier,
            ) {
                CodeRow(number, row)
            }
        }
        if (answer == null) {
            ChoiceDivider()
            ChoiceRow(onClick = { onChoose(ALL_MATCH) }) {
                Text(stringResource(R.string.contact_same))
            }
        }
    }
}

@Composable
private fun CodeDetails(difference: Int?) {
    if (difference == null) {
        FeedbackText(stringResource(R.string.contact_equal))
    } else {
        FeedbackText(stringResource(R.string.contact_difference, difference))
        FeedbackText(stringResource(R.string.contact_explain))
    }
}

@Composable
@ReadOnlyComposable
private fun codeAnswer(answer: Int): String =
    if (answer == ALL_MATCH) stringResource(R.string.contact_same)
    else stringResource(R.string.contact_row, answer)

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
