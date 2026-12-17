// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

internal fun WelcomeInk.draw(frame: WelcomeFrame) {
    val (a, b) = frame
    for (right in listOf(false, true)) {
        val shape = frame.device(right)
        at(shape.x, shape.y, shape.scale, shape.turn) {
            val outline = if (right) 1 - frame.mark else 1f
            if (outline > 0f) tint(outline).box(shape.width, shape.height, shape.radius, shape.pen)
            val bars =
                when {
                    a.hasPhone(right) && b.hasPhone(right) -> 1f
                    a.hasPhone(right) -> frame.outgoing
                    b.hasPhone(right) -> frame.incoming
                    else -> 0f
                }
            if (bars > 0f) {
                val y = shape.height / 2 - 7
                tint(bars).line(-5f, -y, 5f, -y, width = 2.5f)
                tint(bars).line(-6f, y, 6f, y, width = 2.5f)
            }
            if (frame.outgoing > 0f) tint(frame.outgoing).details(a, right)
            if (frame.incoming > 0f) tint(frame.incoming).details(b, right)
        }
    }
    if (frame.outgoing > 0f) tint(frame.outgoing).accents(a)
    if (frame.incoming > 0f) tint(frame.incoming).accents(b)
    packet(frame)
}

private fun WelcomeInk.details(pose: WelcomePose, right: Boolean) {
    when (pose.page) {
        WelcomeStep.Meet -> at(0f, 30f) { arc(17f, 180f, 360f) }
        WelcomeStep.Compare,
        WelcomeStep.Request,
        WelcomeStep.Reply -> Unit
        WelcomeStep.Decide,
        WelcomeStep.Ready ->
            if (right) {
                at(0f, 0f, pose.beat(2)) { checkMark() }
            } else paper()
        WelcomeStep.Call -> if (right) question() else voice(pose)
        WelcomeStep.Pair -> {
            code()
            val half = 3 * pose.beat(2) + 10 * pose.beat(5)
            val x = 10 * (pose.beat(3) + pose.beat(4) - 1) * (1 - pose.beat(5))
            if (half > 0) line(x - half, 12f, x + half, 12f, width = 2f)
        }
        WelcomeStep.Expiry ->
            if (right) {
                at(0f, 0f, pose.beat(2)) {
                    line(0f, 0f, -7f, -4f)
                    val turn = 90 * (pose.beat(3) + pose.beat(4) + pose.beat(5) - 3)
                    at(0f, 0f, turn = turn) { line(0f, 0f, 0f, -14f) }
                    dot(0f, 0f, radius = 2.4f)
                }
            } else {
                paper()
                at(-5f, 10f, pose.beat(1)) { checkMark() }
            }
        WelcomeStep.Practice -> if (!right) at(0f, 0f, pose.beat(1)) { code() }
    }
}

private fun WelcomeInk.checkMark() = line(-7f, 0f, -2f, 5f, 8f, -6f)

private fun WelcomeInk.paper() {
    line(-13f, -17f, 12f, -17f)
    line(-13f, -7f, 3f, -7f)
}

private fun WelcomeInk.voice(pose: WelcomePose) {
    val heights = floatArrayOf(5f, 10f, 16f, 8f, 4f)
    for (i in -2..2) {
        val height = heights[i + 2] + pose.ring * (if (i % 2 == 0) -3 else 5)
        val extent = height * (1 - pose.beat(5))
        line(i * 6f, -extent, i * 6f, extent.coerceAtLeast(0.1f))
    }
}

private fun WelcomeInk.question() {
    line(-7f, 16f, -14f, 21f, -14f, 15f)
    at(0f, -4f) { arc(5f, 190f, 435f, pen = 2.6f) }
    line(1.3f, 0.8f, 0f, 3f, width = 2.6f)
    dot(0f, 9f, radius = 1.6f)
}

private fun WelcomeInk.code() {
    line(-13f, -5f, -7f, -5f, -7f, 0f, -13f, 0f, -13f, 5f, -7f, 5f, width = 2f)
    line(-3f, -5f, -3f, 0f, 3f, 0f, width = 2f)
    line(3f, -5f, 3f, 5f, width = 2f)
    line(7f, -5f, 13f, -5f, 9f, 5f, width = 2f)
}

private fun WelcomeInk.accents(pose: WelcomePose) {
    when (pose.page) {
        WelcomeStep.Meet ->
            at(58f, 17f, pose.beat(2)) {
                line(0f, 0f, 0f, -8f)
                line(-7f, 3f, -12f, -2f)
                line(7f, 3f, 12f, -2f)
            }
        WelcomeStep.Compare ->
            at(56f, 42f, pose.beat(2)) {
                line(-8f, -4f, 8f, -4f)
                line(-8f, 4f, 8f, 4f)
            }
        WelcomeStep.Call ->
            if (pose.ring > 0) {
                for (side in -1..1 step 2) {
                    at(45f, 42f, turn = if (side > 0) 0f else 180f) {
                        arc(32f, -22 * pose.ring, 22 * pose.ring)
                        arc(40f, -22 * pose.ring, 22 * pose.ring)
                    }
                }
            }
        WelcomeStep.Request,
        WelcomeStep.Reply ->
            if (pose.beat(4) > 0) {
                at(90f, 42f, turn = if (pose.page == WelcomeStep.Reply) 180f else 0f) {
                    for (x in -25..-3 step 11) dot(x.toFloat(), 0f, radius = 2 * pose.beat(4))
                    at(16f, 0f, pose.beat(5)) {
                        line(-8f, 0f, 9f, 0f)
                        line(2f, -7f, 9f, 0f, 2f, 7f)
                    }
                }
            }
        WelcomeStep.Practice ->
            at(131 + 17 * pose.beat(2), 42f, pose.beat(2)) {
                line(-6f, 15f, -15f, 22f, -15f, 10f)
                box(44f, 34f, radius = 9f)
                checkMark()
            }
        else -> Unit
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
        line(
            -12 + 5 * match + 5 * reply,
            -7 + 7 * match - 2 * reply,
            -2 * match,
            1 + 4 * match - 10 * reply,
            12 - 4 * match - 6 * reply,
            -7 + match - 2 * reply,
            width = 2.3f + 0.7f * match - 0.3f * reply,
        )
        if (frame.outgoing > 0f) tint(frame.outgoing).stamp(a)
        if (frame.incoming > 0f) tint(frame.incoming).stamp(b)
    }
}

private fun WelcomeInk.stamp(pose: WelcomePose) {
    when (pose.page) {
        WelcomeStep.Request ->
            at(9f, 11 + 5 * pose.beat(1), pose.beat(1)) {
                val lift = 5 * (1 - pose.beat(2))
                clearShackle(lift)
                at(0f, -8 - lift) { arc(4.5f, 180f, 360f, pen = 2.4f) }
                line(-4.5f, -8 - lift, -4.5f, -4f, width = 2.4f)
                line(4.5f, -8 - lift, 4.5f, -5 - lift, width = 2.4f)
                box(16f, 12f, radius = 3f, pen = 2.4f)
                dot(0f, 0f, radius = 1.5f)
            }
        WelcomeStep.Reply -> {
            at(-6f, -1f, pose.beat(1)) { line(-2f, 4f, 2f, -3f, 3f, 2f, 7f, -1f, width = 2f) }
            at(7f, 9f, pose.beat(2)) {
                box(20f, 20f, radius = 10f, pen = 2.5f)
                line(-3.5f, -3.5f, 3.5f, 3.5f, width = 2.3f)
                line(-3.5f, 3.5f, 3.5f, -3.5f, width = 2.3f)
            }
        }
        else -> Unit
    }
}
