// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.ui.graphics.Path

private fun strokePath(vararg coordinates: Float) =
    Path().apply {
        moveTo(coordinates[0], coordinates[1])
        for (i in 2 until coordinates.size step 2) lineTo(coordinates[i], coordinates[i + 1])
    }

private val checkMark = strokePath(-7f, 0f, -2f, 5f, 8f, -6f)
private val paper = listOf(strokePath(-13f, -17f, 12f, -17f), strokePath(-13f, -7f, 3f, -7f))
private val hourHand = strokePath(0f, 0f, -7f, -4f)
private val minuteHand = strokePath(0f, 0f, 0f, -14f)
private val questionTail = strokePath(-7f, 16f, -14f, 21f, -14f, 15f)
private val questionStem = strokePath(1.3f, 0.8f, 0f, 3f)
private val codeStrokes =
    listOf(
        strokePath(-13f, -5f, -7f, -5f, -7f, 0f, -13f, 0f, -13f, 5f, -7f, 5f),
        strokePath(-3f, -5f, -3f, 0f, 3f, 0f),
        strokePath(3f, -5f, 3f, 5f),
        strokePath(7f, -5f, 13f, -5f, 9f, 5f),
    )
private val greeting =
    listOf(
        strokePath(0f, 0f, 0f, -8f),
        strokePath(-7f, 3f, -12f, -2f),
        strokePath(7f, 3f, 12f, -2f),
    )
private val equalSign = listOf(strokePath(-8f, -4f, 8f, -4f), strokePath(-8f, 4f, 8f, 4f))
private val arrowShaft = strokePath(-8f, 0f, 9f, 0f)
private val arrowHead = strokePath(2f, -7f, 9f, 0f, 2f, 7f)
private val replyTail = strokePath(-6f, 15f, -15f, 22f, -15f, 10f)
private val signature = strokePath(-2f, 4f, 2f, -3f, 3f, 2f, 7f, -1f)
private val crossDown = strokePath(-3.5f, -3.5f, 3.5f, 3.5f)
private val crossUp = strokePath(-3.5f, 3.5f, 3.5f, -3.5f)
private val waveHeights = floatArrayOf(5f, 10f, 16f, 8f, 4f)
private val trail = -25..-3 step 11

internal fun WelcomeInk.draw(frame: WelcomeFrame, emphasis: WelcomeEmphasis) {
    device(frame, right = false, emphasis.code)
    device(frame, right = true, 1f)
    if (frame.outgoing > 0f) tint(frame.outgoing * emphasis.reply).accents(frame.start)
    if (frame.incoming > 0f) tint(frame.incoming * emphasis.reply).accents(frame.end)
    packet(frame)
}

private fun WelcomeInk.device(frame: WelcomeFrame, right: Boolean, opacity: Float) {
    val (a, b) = frame
    val shape = frame.device(right)
    val bars =
        when {
            a.hasPhone(right) && b.hasPhone(right) -> 1f
            a.hasPhone(right) -> frame.outgoing
            b.hasPhone(right) -> frame.incoming
            else -> 0f
        }
    at(shape.x, shape.y, shape.scale, shape.turn) {
        val outline = if (right) (1f - 2f * frame.mark).coerceAtLeast(0f) else 1f
        if (outline > 0f)
            tint(outline * opacity).box(shape.width, shape.height, shape.radius, shape.pen)
        if (bars > 0f) {
            val y = shape.height / 2 - 7
            val speaker = strokePath(-5f, -y, 5f, -y)
            val home = strokePath(-6f, y, 6f, y)
            val phoneInk = tint(bars)
            phoneInk.line(speaker, width = 2.5f)
            phoneInk.line(home, width = 2.5f)
        }
        if (frame.outgoing > 0f) tint(frame.outgoing * opacity).details(a, right)
        if (frame.incoming > 0f) tint(frame.incoming * opacity).details(b, right)
    }
}

private fun WelcomeInk.details(pose: WelcomePose, right: Boolean) {
    when (pose.page) {
        WelcomeStep.Meet -> at(x = 0f, y = 30f) { arc(radius = 17f, from = 180f, to = 360f) }
        WelcomeStep.Compare,
        WelcomeStep.Request,
        WelcomeStep.Reply -> Unit
        WelcomeStep.Decide,
        WelcomeStep.Ready ->
            if (right) {
                at(0f, 0f, pose.beat(2)) { line(checkMark) }
            } else lines(paper)
        WelcomeStep.Call -> if (right) question() else voice(pose)
        WelcomeStep.Pair -> {
            lines(codeStrokes, width = 2f)
            val half = 3 * pose.beat(2) + 10 * pose.beat(5)
            val x = 10 * (pose.beat(3) + pose.beat(4) - 1) * (1 - pose.beat(5))
            if (half > 0) {
                val highlight = strokePath(x - half, 12f, x + half, 12f)
                line(highlight, width = 2f)
            }
        }
        WelcomeStep.Expiry ->
            if (right) {
                at(0f, 0f, pose.beat(2)) {
                    line(hourHand)
                    val turn = 90 * (pose.beat(3) + pose.beat(4) + pose.beat(5) - 3)
                    at(0f, 0f, turn = turn) { line(minuteHand) }
                    dot(0f, 0f, radius = 2.4f)
                }
            } else {
                lines(paper)
                at(x = -5f, y = 10f, scale = pose.beat(1)) { line(checkMark) }
            }
        WelcomeStep.Practice ->
            if (!right) at(0f, 0f, pose.beat(1)) { lines(codeStrokes, width = 2f) }
    }
}

private fun WelcomeInk.voice(pose: WelcomePose) {
    for ((index, height) in waveHeights.withIndex()) {
        val x = (index - 2) * 6f
        val amplitude = height + pose.ring * (if (index % 2 == 0) -3 else 5)
        val extent = amplitude * (1 - pose.beat(5))
        val bar = strokePath(x, -extent, x, extent.coerceAtLeast(0.1f))
        line(bar)
    }
}

private fun WelcomeInk.question() {
    line(questionTail)
    at(x = 0f, y = -4f) { arc(radius = 5f, from = 190f, to = 435f, pen = 2.6f) }
    line(questionStem, width = 2.6f)
    dot(x = 0f, y = 9f, radius = 1.6f)
}

private fun WelcomeInk.accents(pose: WelcomePose) {
    when (pose.page) {
        WelcomeStep.Meet ->
            at(x = 58f, y = 17f, scale = pose.beat(2)) {
                lines(greeting)
            }
        WelcomeStep.Compare ->
            at(x = 56f, y = STAGE_Y, scale = pose.beat(2)) {
                lines(equalSign)
            }
        WelcomeStep.Call -> ring(pose.ring)
        WelcomeStep.Request,
        WelcomeStep.Reply -> transferTrail(pose)
        WelcomeStep.Practice ->
            at(x = 131 + 17 * pose.beat(2), y = STAGE_Y, scale = pose.beat(2)) {
                line(replyTail)
                box(width = 44f, height = 34f, radius = 9f)
                line(checkMark)
            }
        else -> Unit
    }
}

private fun WelcomeInk.ring(amount: Float) {
    if (amount <= 0f) return
    val sweep = 22 * amount
    for (side in -1..1 step 2) {
        at(x = 45f, y = STAGE_Y, turn = if (side > 0) 0f else 180f) {
            arc(radius = 32f, from = -sweep, to = sweep)
            arc(radius = 40f, from = -sweep, to = sweep)
        }
    }
}

private fun WelcomeInk.transferTrail(pose: WelcomePose) {
    val dots = pose.beat(4)
    if (dots <= 0f) return
    val arrow = pose.beat(5)
    at(STAGE_X, STAGE_Y, turn = if (pose.page == WelcomeStep.Reply) 180f else 0f) {
        for (x in trail) dot(x.toFloat(), 0f, radius = 2 * dots)
        at(x = 16f, y = 0f, scale = arrow) {
            line(arrowShaft)
            line(arrowHead)
        }
    }
}

/** Match the three points of the check, envelope flap and header of the reply. */
private fun WelcomeInk.packet(frame: WelcomeFrame) {
    val (a, b, t) = frame
    val first = a.packet()
    val last = b.packet()
    val shape =
        when {
            first != null && last != null -> first.toward(last, t)
            first != null -> first.copy(scale = first.scale * (1 - t))
            last != null -> last.copy(scale = last.scale * t)
            else -> return
        }
    at(shape.x, shape.y, shape.scale) {
        box(shape.width, shape.height, shape.radius, shape.pen)
        val fold =
            when {
                first == null -> b.fold
                last == null -> a.fold
                else -> mix(a.fold, b.fold, t)
            }
        val match = (-fold).coerceAtLeast(0f)
        val reply = fold.coerceAtLeast(0f)
        val flap =
            strokePath(
                -12 + 5 * match + 5 * reply,
                -7 + 7 * match - 2 * reply,
                -2 * match,
                1 + 4 * match - 10 * reply,
                12 - 4 * match - 6 * reply,
                -7 + match - 2 * reply,
            )
        line(flap, width = 2.3f + 0.7f * match - 0.3f * reply)
        if (frame.outgoing > 0f) tint(frame.outgoing).stamp(a)
        if (frame.incoming > 0f) tint(frame.incoming).stamp(b)
    }
}

private fun WelcomeInk.stamp(pose: WelcomePose) {
    when (pose.page) {
        WelcomeStep.Request ->
            at(x = 9f, y = 11 + 5 * pose.beat(1), scale = pose.beat(1)) {
                val lift = 5 * (1 - pose.beat(2))
                clearShackle(lift)
                val top = -8 - lift
                val shackleRadius = 4.5f
                val hinge = strokePath(-shackleRadius, top, -shackleRadius, -4f)
                val latch = strokePath(shackleRadius, top, shackleRadius, -5 - lift)
                at(0f, top) { arc(shackleRadius, from = 180f, to = 360f, pen = 2.4f) }
                line(hinge, width = 2.4f)
                line(latch, width = 2.4f)
                box(width = 16f, height = 12f, radius = 3f, pen = 2.4f)
                dot(0f, 0f, radius = 1.5f)
            }
        WelcomeStep.Reply -> {
            at(x = -6f, y = -1f, scale = pose.beat(1)) { line(signature, width = 2f) }
            at(x = 7f, y = 9f, scale = pose.beat(2)) {
                box(width = 20f, height = 20f, radius = 10f, pen = 2.5f)
                line(crossDown, width = 2.3f)
                line(crossUp, width = 2.3f)
            }
        }
        else -> Unit
    }
}
