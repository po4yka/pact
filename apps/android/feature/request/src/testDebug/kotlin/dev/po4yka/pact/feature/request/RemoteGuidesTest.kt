// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
class RemoteGuidesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun expandedChannelInstructions() {
        compose.setContent { Themed { Column { RemoteGuides(initiallyExpanded = true) } } }
        compose.onNodeWithText("iMessage", substring = true).assertIsDisplayed()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/remote_guides_ru.png")
    }

    @Test
    fun expandAndReadAllThreeChannelInstructions() {
        compose.setContent {
            Themed {
                Column(Modifier.verticalScroll(rememberScrollState())) { RemoteGuides() }
            }
        }
        val toggle = compose.onNodeWithText("Как выбрать чат")
        toggle.performClick()
        for (name in listOf("Signal", "Telegram", "iMessage")) {
            compose.onNodeWithText(name, substring = true).performScrollTo().assertIsDisplayed()
        }
        toggle.performScrollTo().performClick()
        compose.onNodeWithText("Telegram", substring = true).assertDoesNotExist()
    }
}
