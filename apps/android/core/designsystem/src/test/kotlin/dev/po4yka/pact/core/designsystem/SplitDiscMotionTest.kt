// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitDiscMotionTest {
    @get:Rule val compose = createComposeRule()

    private fun frame(): List<Int> {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val y = pixels.height / 2
        assertTrue("The cut closed", pixels[pixels.width / 2, y].red > 0.9f)
        val x = pixels.width / 2
        fun darkest(rows: IntRange) = rows.minOf { pixels[x, it].red }
        val top = darkest(0 until y)
        val bottom = darkest(y until pixels.height)
        assertTrue("Missing seal", top < 0.5f && bottom < 0.5f)
        assertEquals(top, bottom, 0.02f)
        return (0 until pixels.height).map { pixels[x, it].toArgb() }
    }

    @Test
    fun theCompactHeaderNeverMovesAndHigherContrastChangesTheImpression() {
        val contrast = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme(darkTheme = false) {
                Surface { DiscFace(0, Modifier.size(64.dp), DiscEnvironment(true, contrast.value)) }
            }
        }
        val initial = frame()
        compose.mainClock.advanceTimeBy(128)
        assertEquals(initial, frame())
        compose.mainClock.advanceTimeBy(384)
        assertEquals(initial, frame())
        compose.runOnIdle {
            contrast.value = true
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(32)
        val strong = frame()
        assertNotEquals(initial, strong)
        assertEquals(initial[5], strong[5])
    }

    @Test
    fun theEntranceKeepsTheCutOpenAndDisablingMotionSettlesImmediately() {
        val enabled = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme(darkTheme = false) {
                Surface {
                    SettlingDisc(true, DiscEnvironment(enabled.value, false), Modifier.size(240.dp))
                }
            }
        }
        val initial = frame()
        compose.mainClock.advanceTimeBy(112)
        val middle = frame()
        assertNotEquals(initial, middle)
        compose.runOnIdle { enabled.value = false }
        compose.mainClock.advanceTimeBy(32)
        val settled = frame()
        assertNotEquals(middle, settled)
        compose.runOnIdle { enabled.value = true }
        compose.mainClock.advanceTimeBy(400)
        assertEquals(settled, frame())
    }

    @Test
    fun onlyANewAnswerFadesInAndRemovingMotionFinishesIt() {
        val motion = mutableStateOf(true)
        val active = mutableStateOf(true)
        lateinit var alpha: State<Float>
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme { alpha = rememberEmphasis(active.value, motion.value) }
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1f, alpha.value)
        compose.runOnIdle {
            active.value = false
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0f, alpha.value)
        compose.runOnIdle {
            active.value = true
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(64)
        assertTrue(alpha.value > 0f && alpha.value < 1f)
        compose.runOnIdle {
            motion.value = false
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1f, alpha.value)
        compose.runOnIdle {
            active.value = false
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0f, alpha.value)
        compose.runOnIdle {
            active.value = true
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1f, alpha.value)
    }

    @Test
    fun theEmphasisMovesFromTheFirstHalfToTheSecond() {
        val stage = mutableIntStateOf(1)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme(darkTheme = false) {
                Surface {
                    SplitDisc(stage.intValue, Modifier.size(256.dp))
                }
            }
        }
        val disc = compose.onRoot()
        fun tone(): Float {
            val pixels = disc.captureToImage().toPixelMap()
            val x = pixels.width / 2
            val y = pixels.height / 2
            val upper = (0 until y).minOf { pixels[x, it].red }
            val lower = (y until pixels.height).minOf { pixels[x, it].red }
            val background = pixels[0, 0].red
            val ink = minOf(upper, lower)
            return (upper - lower) / (background - ink)
        }
        fun advanceFrame(): Float {
            compose.mainClock.advanceTimeBy(32)
            return tone()
        }
        repeat(20) { advanceFrame() }
        val first = tone()
        compose.runOnIdle { stage.intValue = 2 }
        val transition = List(20) { advanceFrame() }
        val last = transition.last()
        assertEquals(-0.48f, first, 0.02f)
        assertEquals(0.48f, last, 0.02f)
        assertTrue(
            "Expected an intermediate tone, got $transition",
            transition.any { it > first && it < last },
        )
        compose.runOnIdle { stage.intValue = 0 }
        repeat(20) { advanceFrame() }
        assertEquals(0f, tone(), 0.02f)
    }
}
