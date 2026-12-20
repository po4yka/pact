// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomeMotionTest {
    @Test
    fun bothPhonesFinishTheComparisonBeforeThePaperArrives() {
        val page = WelcomeStep.Compare
        assertEquals(5, page.cues.size)
        assertTrue(page.cues.sum() < checkNotNull(page.beat))
        val last = WelcomePose(page, page.cues.size.toFloat())
        assertEquals(1f, last.beat(5))
        assertEquals(0f, WelcomeFrame(last).paperOpacity)
        val choice = WelcomeFrame(WelcomePose(WelcomeStep.Practice, 2f))
        assertEquals(1f, choice.mark)
        assertTrue(choice.device(false).x < 60 && choice.device(true).x > 60)
    }

    @Test
    fun adjacentScenesShareTheirOutlinesAndCanReverseInFlight() {
        for (page in WelcomeStep.entries.dropLast(1)) {
            val a = WelcomePose(page, page.cues.size.toFloat())
            val b = WelcomePose(checkNotNull(page.next))
            val track = WelcomeTrack(a).advance(b)
            assertEquals(WelcomeFrame(a), track.frame(0f))
            assertEquals(WelcomeFrame(b), track.frame(1f))
            val half = track.frame(0.5f)
            val back = track.advance(a)
            assertEquals(half, back.frame(0.5f))
            assertEquals(0, back.cursor)
            assertEquals(WelcomeFrame(a), back.frame(back.cursor.toFloat()))
            val repeated = back.advance(b)
            assertEquals(half, repeated.frame(0.5f))
            assertEquals(1, repeated.cursor)
            for (right in listOf(false, true)) {
                assertEquals(a.device(right).toward(b.device(right), 0.5f), half.device(right))
                assertEquals(half.device(right), back.frame(0.5f).device(right))
                assertEquals(
                    a.device(right).toward(b.device(right), 0.25f),
                    back.frame(0.25f).device(right),
                )
            }
        }
    }

    @Test
    fun backWithdrawsTheCancelledTitleAndReturnsThePhoneWithoutAnExtraStop() {
        val call = WelcomePose(WelcomeStep.Call, 6f)
        val pair = WelcomePose(WelcomeStep.Pair)
        val track = WelcomeTrack(call).advance(pair).advance(call)
        var x = track.frame(0.5f).device(true).x
        var title = WelcomeTypography(track.frame(0.5f)).visibility(WelcomeLine.Lead, false)
        for (percent in 49 downTo 1) {
            val frame = track.frame(percent / 100f)
            val visible = WelcomeTypography(frame).visibility(WelcomeLine.Lead, false)
            assertTrue(frame.device(true).x < x)
            assertTrue(visible <= title)
            x = frame.device(true).x
            title = visible
        }
        assertEquals(0f, title)
        val partial = WelcomeTrack(WelcomePose(WelcomeStep.Call, 2f)).advance(pair)
        val settled = partial.advance(call)
        assertEquals(partial.frame(0.5f), settled.frame(0.5f))
        assertEquals(WelcomeFrame(call), settled.frame(settled.cursor.toFloat()))
    }

    @Test
    fun controlsFollowTheSameFrameInBothDirections() {
        val ready = WelcomePose(WelcomeStep.Ready)
        val call = WelcomePose(WelcomeStep.Call)
        val expiry = WelcomePose(WelcomeStep.Expiry)
        val end = WelcomePose(WelcomeStep.Practice, 2f)
        val opening = WelcomeFrame.between(WelcomePose(WelcomeStep.Decide, 2f), ready, 0.35f)
        assertTrue(WelcomeControl.Primary.visibility(opening) > 0f)
        assertEquals(0f, WelcomeControl.Secondary.visibility(opening))
        assertEquals(1f, opening.paperOpacity)
        assertEquals(0f, opening.paperTravel)
        val unsealed = WelcomePose(WelcomeStep.Decide, 1f)
        val last = WelcomePose(WelcomeStep.Decide, 2f)
        assertEquals(0.72f, WelcomeFrame(unsealed).paperTravel)
        assertEquals(0.36f, WelcomeFrame.between(unsealed, last, 0.5f).paperTravel)
        assertEquals(0f, WelcomeFrame(call).paperOpacity)
        val middle = WelcomeFrame.between(ready, call, 0.5f)
        assertEquals(0f, middle.sceneOpacity)
        assertEquals(0.25f, middle.paperOpacity)
        assertEquals(middle.paperOpacity, WelcomeFrame.between(call, ready, 0.5f).paperOpacity)
        assertEquals(1f, opening.outgoing)
        assertEquals(0f, opening.incoming)
        val navigation =
            listOf(WelcomeControl.Meter, WelcomeControl.Playback, WelcomeControl.Arrows)
        for (percent in 0..100) {
            val t = percent / 100f
            val scene = WelcomeFrame.between(call, WelcomePose(WelcomeStep.Pair), t)
            for (control in navigation + WelcomeControl.Skip + WelcomeControl.Brand) {
                assertEquals(1f, control.visibility(scene))
            }
            for ((a, b) in listOf(ready to call, call to ready, expiry to end, end to expiry)) {
                val frame = WelcomeFrame.between(a, b, t)
                val buttons =
                    maxOf(
                        WelcomeControl.Primary.visibility(frame),
                        WelcomeControl.Secondary.visibility(frame),
                    )
                for (control in navigation) assertEquals(0f, buttons * control.visibility(frame))
                assertEquals(
                    0f,
                    WelcomeControl.Brand.visibility(frame) * WelcomeControl.Back.visibility(frame),
                )
            }
        }
        val first = WelcomeFrame(WelcomePose(WelcomeStep.Practice, 1f))
        assertEquals(1f, WelcomeControl.Primary.visibility(first))
        assertEquals(0f, WelcomeControl.Secondary.visibility(first))
        assertEquals(1f, WelcomeControl.Secondary.visibility(WelcomeFrame(end)))
    }

    @Test
    fun textUsesTheIconPositionAndKeepsPhrasesSeparate() {
        val call = WelcomePose(WelcomeStep.Call, 6f)
        val pair = WelcomePose(WelcomeStep.Pair)
        val track = WelcomeTrack(call).advance(pair)
        val back = WelcomeTrack(pair).advance(call)
        val interrupted = track.advance(call)
        for (percent in 1..99) {
            val position = percent / 100f
            val type = WelcomeTypography(track.frame(position))
            assertEquals(position, type.progress, 0.0001f)
            for (line in WelcomeLine.entries) {
                val outgoing = type.visibility(line, true)
                for (next in WelcomeLine.entries) {
                    assertEquals(0f, outgoing * type.visibility(next, false))
                }
            }
            assertEquals(-1, WelcomeTypography(back.frame(position)).direction)
            val reverse = WelcomeTypography(interrupted.frame(position))
            for (line in WelcomeLine.entries) {
                assertEquals(type.visibility(line, false), reverse.visibility(line, false), 0.0001f)
            }
        }
        val half = WelcomeTypography(track.frame(0.5f))
        assertTrue(
            half.visibility(WelcomeLine.Lead, false) > half.visibility(WelcomeLine.Focus, false),
        )
        assertEquals(0f, half.visibility(WelcomeLine.Body, false))
        assertEquals(1f, WelcomeTypography(track.frame(1f)).visibility(WelcomeLine.Body, false))
        val opening =
            WelcomeTrack(WelcomePose(WelcomeStep.Meet, 2f))
                .advance(WelcomePose(WelcomeStep.Compare))
        assertEquals(0.5f, WelcomeTypography(opening.frame(0.5f)).emphasis)
        assertEquals(1f, WelcomeTypography(opening.frame(0.5f)).reveal)
    }
}
