// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

internal const val STAGE_X = 90f
internal const val STAGE_Y = 42f
private const val PHONE_OFFSET = 58f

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
    val cue: Float = if (page == WelcomeStep.Ready) page.cues.size.toFloat() else 0f,
) {
    fun beat(index: Int) = (cue - (index - 1)).coerceIn(0f, 1f)

    val ring
        get() = beat(1) - beat(2) + beat(3) - beat(4)

    fun device(right: Boolean): WelcomeOutline {
        val side = if (right) 1 else -1
        return when (page) {
            WelcomeStep.Meet -> {
                val x = 58 + side * (36 - 14 * beat(1))
                WelcomeOutline(x, y = 34f, width = 20f, height = 20f, radius = 10f)
            }
            WelcomeStep.Compare -> {
                val x = 56 + side * (38 - 4 * beat(1))
                phone(x, turn = side * 15 * (1 - beat(1)), scale = 0.75f)
            }
            WelcomeStep.Decide,
            WelcomeStep.Ready -> {
                val turn = 12 * (beat(1) - 1)
                if (right) decisionSeal else decisionSheet.copy(turn = turn)
            }
            WelcomeStep.Call -> {
                val question = beat(6)
                val tilt = 6 * ring - 3 * (beat(2) - beat(3))
                if (right) questionBubble.copy(scale = question) else phone(x = 45f, turn = tilt)
            }
            WelcomeStep.Pair -> {
                val x = STAGE_X + side * (67 - 9 * beat(1))
                phone(x, turn = side * 9 * (1 - beat(1)))
            }
            WelcomeStep.Request,
            WelcomeStep.Reply -> phone(STAGE_X + side * PHONE_OFFSET)
            WelcomeStep.Expiry -> if (right) clock else expirySheet
            WelcomeStep.Practice -> if (right) practiceReply else practiceCode
        }
    }

    private fun phone(x: Float, turn: Float = 0f, scale: Float = 1f) =
        WelcomeOutline(
            x,
            STAGE_Y,
            width = 44f,
            height = 68f,
            radius = 9f,
            scale = scale,
            turn = turn,
        )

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
    fun packet(): WelcomeOutline? =
        when (page) {
            WelcomeStep.Pair -> matchSeal.copy(scale = beat(index = 5))
            WelcomeStep.Request,
            WelcomeStep.Reply -> transfer()
            else -> null
        }

    private fun transfer(): WelcomeOutline {
        val direction = if (page == WelcomeStep.Reply) -1 else 1
        val flight = beat(3) - beat(4)
        val scale = 1 + 0.44f * flight
        val x = STAGE_X + direction * PHONE_OFFSET * (beat(3) + beat(4) - 1)
        val y = STAGE_Y - 6 * flight
        return if (page == WelcomeStep.Request)
            WelcomeOutline(
                x = x - 2 * scale,
                y = y - 5 * beat(1) * scale,
                width = 28f,
                height = 20f,
                radius = 4f,
                scale = scale,
                pen = 2.5f,
            )
        else WelcomeOutline(x, y, width = 25f, height = 31f, radius = 4f, scale = scale, pen = 2.4f)
    }
}

private val decisionSeal = WelcomeOutline(49f, 60f, 32f, 32f, 16f)
private val decisionSheet = WelcomeOutline(30f, STAGE_Y, 46f, 60f, 7f)
private val questionBubble = WelcomeOutline(95f, 23f, 37f, 32f, 10f)
private val clock = WelcomeOutline(70f, 52f, 44f, 44f, 22f)
private val expirySheet = decisionSheet.copy(x = 26f, y = 40f)
private val practiceReply = WelcomeOutline(96f, STAGE_Y, 44f, 34f, 9f)
private val practiceCode = WelcomeOutline(32f, STAGE_Y, 45f, 34f, 7f)
private val matchSeal = decisionSeal.copy(x = STAGE_X, y = STAGE_Y)

internal data class WelcomeFrame(
    val start: WelcomePose,
    val end: WelcomePose = start,
    val t: Float = 0f,
) {
    fun device(right: Boolean): WelcomeOutline {
        val a = start.device(right)
        return if (start == end) a else a.toward(end.device(right), t)
    }

    private val paperWeight
        get() = (if (start.sheet) 1f - t else 0f) + (if (end.sheet) t else 0f)

    val sceneOpacity
        get() = (1f - 2f * paperWeight).coerceAtLeast(0f)

    val paperOpacity
        get() = paperWeight * paperWeight

    val paperTravel: Float
        get() {
            val a = if (start.page == WelcomeStep.Decide) 1f - start.beat(2) else 0f
            val b = if (end.page == WelcomeStep.Decide) 1f - end.beat(2) else 0f
            return 0.72f * (a + (b - a) * t)
        }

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
