// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** Shared controls stay in place. A replacement enters after the old control clears. */
internal enum class WelcomeControl(val enter: Float, val finish: Float, val leave: Float) {
    Brand(enter = 0.42f, finish = 0.94f, leave = 0.42f),
    Back(enter = 0.42f, finish = 0.94f, leave = 0.42f),
    Skip(enter = 0.44f, finish = 0.94f, leave = 0.42f),
    Meter(enter = 0.46f, finish = 0.9f, leave = 0.44f),
    Playback(enter = 0.56f, finish = 0.97f, leave = 0.38f),
    Arrows(enter = 0.64f, finish = 1f, leave = 0.44f),
    Primary(enter = 0.46f, finish = 0.94f, leave = 0.44f),
    Secondary(enter = 0.68f, finish = 1f, leave = 0.36f);

    private fun amount(pose: WelcomePose): Float {
        val page = pose.page
        val present =
            when (this) {
                Brand -> page != WelcomeStep.Practice
                Back -> page == WelcomeStep.Practice
                Skip -> page.previous != null
                Meter,
                Playback,
                Arrows -> page.isScene
                Primary,
                Secondary -> {
                    if (page == WelcomeStep.Practice)
                        return pose.beat(if (this == Primary) 1 else 2)
                    page == WelcomeStep.Ready
                }
            }
        return if (present) 1f else 0f
    }

    fun visibility(frame: WelcomeFrame): Float {
        val a = amount(frame.start)
        val b = amount(frame.end)
        val opening = frame.start.page == WelcomeStep.Decide
        val start = if (!opening) enter else if (this == Primary) 0f else 0.48f
        return when {
            a == b -> a
            a > b -> a * (1f - frame.t / leave).coerceAtLeast(0f)
            else -> b * ((frame.t - start) / (finish - start)).coerceIn(0f, 1f)
        }
    }
}

internal const val CONTROL_THRESHOLD = 0.5f
private const val CONTROL_SCALE = 0.97f
private const val CONTROL_GROWTH = 0.03f
private const val MUTED_WORD_ALPHA = 0.58f

/** Only the draw phase reads [visibility], so a moving control does not compose for each frame. */
internal fun Modifier.controlMotion(
    ready: Boolean,
    offset: Float,
    visibility: () -> Float,
): Modifier {
    val available =
        if (ready) this else semantics(mergeDescendants = true) {}.clearAndSetSemantics {}
    return available.graphicsLayer {
        val amount = visibility()
        alpha = amount
        translationY = (1f - amount) * offset.dp.toPx()
        scaleX = CONTROL_SCALE + CONTROL_GROWTH * amount
        scaleY = scaleX
    }
}

/** The old phrase clears as a unit. The new lines enter in reading order. */
internal enum class WelcomeLine(val enter: Float, val finish: Float, val travel: Float) {
    Lead(enter = 0.46f, finish = 0.84f, travel = 8f),
    Focus(enter = 0.52f, finish = 0.94f, travel = 10f),
    Body(enter = 0.60f, finish = 1f, travel = 12f),
}

internal data class WelcomeTypography(
    val from: WelcomeStep,
    val to: WelcomeStep,
    val progress: Float,
    val emphasis: Float,
    val reveal: Float,
) {
    constructor(
        frame: WelcomeFrame,
    ) : this(
        maxOf(frame.start.page, WelcomeStep.Ready),
        maxOf(frame.end.page, WelcomeStep.Ready),
        frame.t,
        mix(frame.start.headlineWord, frame.end.headlineWord, frame.t),
        if (frame.start.page == WelcomeStep.Meet) frame.start.beat(1) else 1f,
    )

    val direction
        get() = if (from > to) -1 else 1

    fun visibility(line: WelcomeLine, old: Boolean): Float {
        if (from == to) return reveal
        return if (old) (1 - progress / WelcomeLine.Lead.enter).coerceIn(0f, 1f)
        else ((progress - line.enter) / (line.finish - line.enter)).coerceIn(0f, 1f)
    }
}

internal val WelcomePose.headlineWord: Float
    get() = minOf(page, WelcomeStep.Decide).ordinal.toFloat()

private fun Modifier.lineMotion(type: WelcomeTypography, line: WelcomeLine, old: Boolean) =
    graphicsLayer {
        alpha = type.visibility(line, old)
        val travel = if (old) -line.travel else line.travel
        translationY = type.direction * (1 - alpha) * travel.dp.toPx()
    }

@Composable
internal fun WelcomeText(type: WelcomeTypography) {
    Layout(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        content = {
            if (type.from != type.to) {
                Column(Modifier.clearAndSetSemantics {}) { Copy(type.from, type, old = true) }
            }
            Copy(type.to, type, old = false)
        },
    ) { children, constraints ->
        val blocks = children.map { it.measure(constraints) }
        val height =
            mix(blocks.first().height.toFloat(), blocks.last().height.toFloat(), type.progress)
        layout(constraints.maxWidth, height.roundToInt()) {
            blocks.forEach { it.placeRelative(0, 0) }
        }
    }
}

@Composable
private fun Copy(page: WelcomeStep, type: WelcomeTypography, old: Boolean) {
    if (page == WelcomeStep.Ready) WelcomeHeadline(type, old) else WelcomeScene(page, type, old)
}

@Composable
private fun WelcomeHeadline(type: WelcomeTypography, old: Boolean) {
    val meet = stringResource(R.string.welcome_meet)
    val compare = stringResource(R.string.welcome_compare)
    val decide = stringResource(R.string.welcome_decide)
    val spaced = takesSpace(meet)
    Column(
        Modifier.clearAndSetSemantics {
            heading()
            contentDescription = listOf(meet, compare, decide).joinToString(if (spaced) " " else "")
        },
    ) {
        FlowRow(
            Modifier.lineMotion(type, WelcomeLine.Lead, old),
            horizontalArrangement = Arrangement.spacedBy(if (spaced) 8.dp else 0.dp),
        ) {
            Word(meet, type.emphasis)
            Word(compare, type.emphasis - 1)
        }
        Word(decide, type.emphasis - 2, Modifier.lineMotion(type, WelcomeLine.Focus, old))
    }
}

@Composable
private fun Word(word: String, distance: Float, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onBackground
    Text(
        word,
        modifier = modifier,
        style = MaterialTheme.typography.displaySmall,
        fontWeight = FontWeight.Bold,
        color = ink.copy(alpha = mix(1f, MUTED_WORD_ALPHA, abs(distance).coerceAtMost(1f))),
    )
}

private data class SceneText(val lead: Int, val focus: Int, val body: Int)

private fun WelcomeStep.sceneText(): SceneText? =
    when (this) {
        WelcomeStep.Call ->
            SceneText(
                R.string.welcome_call_title,
                R.string.welcome_call_focus,
                R.string.welcome_call_text,
            )
        WelcomeStep.Pair ->
            SceneText(
                R.string.welcome_pair_title,
                R.string.welcome_pair_focus,
                R.string.welcome_pair_text,
            )
        WelcomeStep.Request ->
            SceneText(
                R.string.welcome_request_title,
                R.string.welcome_request_focus,
                R.string.welcome_request_text,
            )
        WelcomeStep.Reply ->
            SceneText(
                R.string.welcome_reply_title,
                R.string.welcome_reply_focus,
                R.string.welcome_reply_text,
            )
        WelcomeStep.Expiry ->
            SceneText(
                R.string.welcome_expiry_title,
                R.string.welcome_expiry_focus,
                R.string.welcome_expiry_text,
            )
        WelcomeStep.Practice ->
            SceneText(
                R.string.welcome_practice_title,
                R.string.welcome_practice_focus,
                R.string.welcome_practice_text,
            )
        else -> null
    }

@Composable
private fun WelcomeScene(page: WelcomeStep, type: WelcomeTypography, old: Boolean) {
    val scene = page.sceneText() ?: return
    val ink = MaterialTheme.colorScheme.onBackground
    val title = MaterialTheme.typography.displaySmall
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
            Text(
                stringResource(scene.lead),
                modifier = Modifier.lineMotion(type, WelcomeLine.Lead, old),
                style = title,
                fontWeight = FontWeight.Bold,
                color = ink.copy(alpha = 0.62f),
            )
            Text(
                stringResource(scene.focus),
                modifier = Modifier.lineMotion(type, WelcomeLine.Focus, old),
                style = title,
                fontWeight = FontWeight.Bold,
                color = ink,
            )
        }
        Text(
            stringResource(scene.body),
            Modifier.padding(top = 18.dp).lineMotion(type, WelcomeLine.Body, old),
            style = MaterialTheme.typography.bodyLarge,
            minLines = 5,
            color = ink,
        )
    }
}

/**
 * Chinese and Japanese end a word of the welcome line with a full-width stop, which takes no space.
 */
private fun takesSpace(word: String): Boolean = !word.endsWith("。")
