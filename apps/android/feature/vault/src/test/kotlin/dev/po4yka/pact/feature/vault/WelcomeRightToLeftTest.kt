// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The manifest of a library test does not support RTL, so the test sets the direction. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WelcomeRightToLeftTest {
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "ur-ldrtl-w390dp-h880dp")
    fun theSealAndTheScenesShareOneEdge() {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                PactTheme(darkTheme = false) {
                    Surface {
                        Column(Modifier.fillMaxWidth()) {
                            for (step in WelcomeStep.entries) {
                                WelcomeDrawing(step) {
                                    WelcomeFrame(WelcomePose(step, step.cues.size.toFloat()))
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/welcome_rtl.png")
    }
}
