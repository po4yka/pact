// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.po4yka.pact.core.designsystem.SplitDisc

/**
 * The frame of a practice tab: a top app bar with the tab name, the practice heading, and the
 * notice. Only a new question returns to the top. A restored answer keeps its scroll position.
 */
@Composable
internal fun Practice(
    @StringRes screen: Int,
    @StringRes title: Int,
    @StringRes notice: Int,
    answered: Boolean,
    content: @Composable (BringIntoViewRequester) -> Unit,
) {
    val scroll = rememberScrollState()
    val feedback = remember { BringIntoViewRequester() }
    var previous by remember { mutableStateOf(answered) }
    LaunchedEffect(answered) {
        if (previous == answered) return@LaunchedEffect
        previous = answered
        if (answered) feedback.bringIntoView() else scroll.scrollTo(0)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(screen), Modifier.semantics { heading() }) },
                windowInsets =
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                    ),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PracticeHeading(title)
                Text(stringResource(notice), style = MaterialTheme.typography.bodyMedium)
                content(feedback)
            }
        }
    }
}

@Composable
private fun PracticeHeading(@StringRes title: Int) {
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
}

/** A rounded group on the content surface. The two exercises put each block in one group. */
@Composable
internal fun PracticeGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = practiceGroupColor(),
    ) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** The color of a [PracticeGroup]. */
@Composable
@ReadOnlyComposable
internal fun practiceGroupColor(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * The fill of a highlighted row in a [PracticeGroup] at [fraction] (0 to 1) of its emphasis:
 * [highlight] blended over [surface], the color of the group. The fill is opaque at each frame of
 * the animation, as the fill of iOS is. Thus the text contrast at each frame is between the
 * contrast on [surface] and the contrast on [highlight]. Use neutral colors only (DESIGN.md §2.1).
 */
internal fun practiceHighlight(surface: Color, highlight: Color, fraction: Float): Color =
    highlight.copy(alpha = highlight.alpha * fraction.coerceIn(0f, 1f)).compositeOver(surface)

/**
 * One row of an answer list. The row is a button while [onClick] is not null. After the answer, the
 * row only shows its content. Its area stays the same.
 */
@Composable
internal fun ChoiceRow(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    ListItem(
        modifier =
            if (onClick == null) modifier
            else modifier.clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        content = content,
    )
}

@Composable
internal fun ChoiceDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

/** The chosen answer, the correct answer, and whether they are the same answer. */
internal data class AnswerResult(val chosen: String, val right: String, val correct: Boolean)

/**
 * The result of one answer: the chosen answer and the correct answer, each with a symbol and text.
 * It uses neutral colors only. A status color is only for a status view (DESIGN.md §2.1).
 */
@Composable
internal fun FeedbackGroup(
    result: AnswerResult,
    @StringRes action: Int,
    onAction: () -> Unit,
    summary: BringIntoViewRequester,
    content: @Composable () -> Unit,
) {
    PracticeGroup {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FeedbackSummary(result, summary, content)
            Button(onClick = onAction, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(action))
            }
        }
    }
}

@Composable
private fun FeedbackSummary(
    result: AnswerResult,
    summary: BringIntoViewRequester,
    content: @Composable () -> Unit,
) {
    val correct = result.correct
    Column(
        Modifier.bringIntoViewRequester(summary).semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(if (correct) R.string.lesson_correct else R.string.lesson_review),
            style = MaterialTheme.typography.titleMedium,
        )
        AnswerLine(
            if (correct) R.drawable.practice_correct else R.drawable.practice_incorrect,
            stringResource(R.string.lesson_your_answer, result.chosen),
        )
        if (!correct) {
            AnswerLine(
                R.drawable.practice_correct,
                stringResource(R.string.lesson_correct_answer, result.right),
            )
        }
        content()
    }
}

@Composable
internal fun AnswerLine(@DrawableRes symbol: Int, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(symbol), contentDescription = null, Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/** One line of explanation in the feedback. */
@Composable
internal fun FeedbackText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyLarge)
}
