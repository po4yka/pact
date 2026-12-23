// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val COMPARISON_CODE_LIMIT = 256

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ru-rRU-w390dp-h1200dp-xxhdpi")
class RemoteGuidesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun overlongPasteCannotSubmitAnEarlierCode() {
        val own = "pact-check1:" + List(16) { "12345678" }.joinToString(" ")
        val peer = own.replace("12345678", "abcdef12")
        compose.setContent {
            Themed {
                Column { RemoteCheck(true, own, Chat.Signal, "") { error("Unexpected check") } }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        val check = compose.onNodeWithText("Сверить код целиком")
        val consent = compose.onNodeWithText("Этот код получен", substring = true)
        field.performTextReplacement(peer)
        consent.performClick()
        check.assertIsEnabled()
        field.performTextReplacement("1".repeat(COMPARISON_CODE_LIMIT + 1))
        check.assertIsNotEnabled()
        compose.onNodeWithText("Код слишком длинный", substring = true).assertIsDisplayed()
        val limit = "2".repeat(COMPARISON_CODE_LIMIT)
        field.performTextReplacement(limit)
        assertEquals(R.string.remote_bad1, RemoteInput.read(limit, own, true).error)
        check.assertIsNotEnabled()
        field.performTextReplacement(peer)
        check.assertIsNotEnabled()
        consent.performClick()
        check.assertIsEnabled()
    }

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
            compose.onNodeWithText(name).performScrollTo().performClick().assertIsSelected()
            compose
                .onNodeWithText("$name ·", substring = true)
                .performScrollTo()
                .assertIsDisplayed()
        }
        compose.onNodeWithText("Свернуть инструкцию").performScrollTo().performClick()
        compose.onNodeWithText("Telegram", substring = true).assertDoesNotExist()
    }
}
