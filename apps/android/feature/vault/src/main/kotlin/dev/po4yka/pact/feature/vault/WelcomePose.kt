// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

/** The same outline can be a head, a phone, a sheet or a clock. */
internal data class WelcomeOutline(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val radius: Float,
    val scale: Float = 1f,
    val turn: Float = 0f,
    val pen: Float = 3f,
) {
    fun toward(other: WelcomeOutline, t: Float) =
        WelcomeOutline(
            mix(x, other.x, t),
            mix(y, other.y, t),
            mix(width, other.width, t),
            mix(height, other.height, t),
            mix(radius, other.radius, t),
            mix(scale, other.scale, t),
            mix(turn, other.turn, t),
            mix(pen, other.pen, t),
        )
}

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

internal data class WelcomePose(
    val page: WelcomeStep,
    val cue: Float = if (page == WelcomeStep.Ready) page.cues().size.toFloat() else 0f,
) {
    fun beat(index: Int) = (cue - (index - 1)).coerceIn(0f, 1f)

    val ring
        get() = beat(1) - beat(2) + beat(3) - beat(4)

    fun device(right: Boolean): WelcomeOutline {
        val side = if (right) 1 else -1
        return when (page) {
            WelcomeStep.Meet -> WelcomeOutline(58 + side * (36 - 14 * beat(1)), 34f, 20f, 20f, 10f)
            WelcomeStep.Compare ->
                phone(56 + side * (38 - 4 * beat(1)), side * 15 * (1 - beat(1)), 0.75f)
            WelcomeStep.Decide,
            WelcomeStep.Ready -> {
                val turn = 12 * (beat(1) - 1)
                if (right) WelcomeOutline(49f, 60f, 32f, 32f, 16f)
                else WelcomeOutline(30f, 42f, 46f, 60f, 7f, turn = turn)
            }
            WelcomeStep.Call ->
                if (right) WelcomeOutline(95f, 23f, 37f, 32f, 10f, beat(6))
                else phone(45f, 6 * ring - 3 * (beat(2) - beat(3)))
            WelcomeStep.Pair -> phone(90 + side * (67 - 9 * beat(1)), side * 9 * (1 - beat(1)))
            WelcomeStep.Request,
            WelcomeStep.Reply -> phone(90f + side * 58)
            WelcomeStep.Expiry ->
                if (right) WelcomeOutline(70f, 52f, 44f, 44f, 22f)
                else WelcomeOutline(26f, 40f, 46f, 60f, 7f)
            WelcomeStep.Practice ->
                if (right) WelcomeOutline(90f, 42f, 43f, 43f, 21.5f)
                else WelcomeOutline(32f, 42f, 45f, 34f, 7f)
        }
    }

    private fun phone(x: Float, turn: Float = 0f, scale: Float = 1f) =
        WelcomeOutline(x, 42f, 44f, 68f, 9f, scale, turn)

    fun hasPhone(right: Boolean) =
        when (page) {
            WelcomeStep.Compare,
            WelcomeStep.Pair,
            WelcomeStep.Request,
            WelcomeStep.Reply -> true
            WelcomeStep.Call -> !right
            else -> false
        }

    val sheet
        get() = page == WelcomeStep.Decide || page == WelcomeStep.Ready

    val fold
        get() =
            when (page) {
                WelcomeStep.Pair -> -1f
                WelcomeStep.Reply -> 1f
                else -> 0f
            }

    /** The match seal travels into the first phone. Its check becomes the flap. */
    fun packet(): WelcomeOutline? {
        if (page == WelcomeStep.Pair) return WelcomeOutline(90f, 42f, 32f, 32f, 16f, beat(5))
        if (page != WelcomeStep.Request && page != WelcomeStep.Reply) return null
        val direction = if (page == WelcomeStep.Reply) -1 else 1
        val flight = beat(3) - beat(4)
        val scale = 1 + 0.44f * flight
        val x = 90 + direction * 58 * (beat(3) + beat(4) - 1)
        val y = 42 - 6 * flight
        return if (page == WelcomeStep.Request)
            WelcomeOutline(x - 2 * scale, y - 5 * beat(1) * scale, 28f, 20f, 4f, scale, pen = 2.5f)
        else WelcomeOutline(x, y, 25f, 31f, 4f, scale, pen = 2.4f)
    }
}

internal data class WelcomeFrame(
    val start: WelcomePose,
    val end: WelcomePose = start,
    val t: Float = 0f,
) {
    fun device(right: Boolean): WelcomeOutline {
        val a = start.device(right)
        return if (start == end) a else a.toward(end.device(right), t)
    }

    // Clear the inner strokes before the next ones appear inside the same outline.
    val outgoing
        get() = if (start.sheet && end.sheet) 1f else (1 - 2 * t).coerceAtLeast(0f)

    val incoming
        get() = if (start.sheet && end.sheet) 0f else (2 * t - 1).coerceAtLeast(0f)

    val mark
        get() =
            mix(
                if (start.page == WelcomeStep.Practice) 1f else 0f,
                if (end.page == WelcomeStep.Practice) 1f else 0f,
                t,
            )

    companion object {
        fun between(a: WelcomePose, b: WelcomePose, t: Float): WelcomeFrame =
            when {
                t <= 0f -> WelcomeFrame(a)
                t >= 1f -> WelcomeFrame(b)
                a.page == b.page -> WelcomeFrame(a.copy(cue = mix(a.cue, b.cue, t)))
                else -> WelcomeFrame(a, b, t)
            }
    }
}
