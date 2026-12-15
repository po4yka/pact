// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitDiscMotionTest {
    @get:Rule val compose = createComposeRule()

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
            val center = pixels.height / 2
            return pixels[pixels.width * 2 / 5, center].red -
                pixels[pixels.width * 3 / 5, center].red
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
        assertTrue("Expected opposite emphasis, got $first and $last", first < 0 && last > 0)
        assertTrue(
            "Expected an intermediate tone, got $transition",
            transition.any { it > first && it < last },
        )
    }
}
