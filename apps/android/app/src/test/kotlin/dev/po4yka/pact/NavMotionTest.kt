// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class NavMotionTest {
    init {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager)
            .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "en-ldltr-w390dp-h800dp")
    fun aNewScreenComesFromTheRight() = assertTrue(newScreenOffset() > 0)

    @Test
    @Config(qualifiers = "ar-ldrtl-w390dp-h800dp")
    fun aNewScreenComesFromTheLeftInARightToLeftLayout() = assertTrue(newScreenOffset() < 0)

    /** The distance of the new screen from its final position early in the transition. */
    private fun newScreenOffset(): Float {
        val opened = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme {
                val transitions = rememberNavTransitions()
                Box(Modifier.size(300.dp)) {
                    AnimatedContent(opened.value, transitionSpec = { transitions.push }) {
                        Box(Modifier.size(300.dp).testTag("screen $it"))
                    }
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val rest = left("screen false")
        compose.runOnIdle { opened.value = true }
        compose.mainClock.advanceTimeUntil {
            compose.onAllNodesWithTag("screen true").fetchSemanticsNodes().isNotEmpty()
        }
        return left("screen true") - rest
    }

    private fun left(tag: String): Float =
        compose.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.x
}
