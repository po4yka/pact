// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PracticeScreenTest {
    @get:Rule val composeRule = createComposeRule()

    private fun capture(name: String) {
        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/practice_$name.png")
    }

    @Test
    fun theReplyExerciseShowsTheChosenAndTheRightAnswerTogether() {
        composeRule.setContent { PactTheme(darkTheme = false) { RequestPractice() } }

        composeRule.onNodeWithText("Requests").assertIsDisplayed()
        capture("requests")
        composeRule.onNodeWithText("Request approved").performClick()
        composeRule.onNodeWithText("Your answer: Request approved").assertIsDisplayed()
        composeRule.onNodeWithText("Correct answer: Request declined").assertIsDisplayed()
        capture("requests_answered")
    }

    @Test
    fun aCorrectReplyAnswerShowsOnlyTheChosenAnswer() {
        composeRule.setContent { PactTheme(darkTheme = true) { RequestPractice() } }

        composeRule.onNodeWithText("Request declined").performClick()
        composeRule.onNodeWithText("Correct").assertIsDisplayed()
        composeRule.onNodeWithText("Your answer: Request declined").assertIsDisplayed()
        capture("requests_correct_dark")
    }

    @Test
    fun theCodeExerciseShowsTheChosenAndTheRightRow() {
        composeRule.setContent {
            PactTheme(darkTheme = false) { ContactPractice(newExercise = { sampleExercise }) }
        }

        composeRule.onNodeWithText("Contacts").assertIsDisplayed()
        capture("contacts")
        composeRule.onNodeWithText("All rows match").performClick()
        composeRule.onNodeWithText("Your answer: All rows match").assertIsDisplayed()
        composeRule.onNodeWithText("Correct answer: Row 2").assertIsDisplayed()
        capture("contacts_answered")
    }

    @Test
    fun theCodeExerciseKeepsItsCodesAndAnswerAfterRecreation() {
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            PactTheme(darkTheme = false) { ContactPractice(newExercise = { CodeExercise() }) }
        }
        composeRule.onNodeWithText("All rows match").performClick()
        val chosen = "Your answer: All rows match"
        composeRule.onNodeWithText(chosen, substring = true).assertIsDisplayed()
        val codes = firstRow()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText(chosen, substring = true).assertIsDisplayed()
        assertEquals(codes, firstRow())
    }

    @Test
    @Config(qualifiers = "ru-rRU-w411dp-h891dp-xxhdpi")
    fun theRussianReplyExerciseUsesTheSameLayout() {
        composeRule.setContent { PactTheme(darkTheme = false) { RequestPractice() } }

        composeRule.onNodeWithText("Запросы").assertIsDisplayed()
        composeRule.onNodeWithText("Запрос подтверждён").performClick()
        composeRule.onNodeWithText("Ваш ответ: Запрос подтверждён").assertIsDisplayed()
        capture("requests_answered_ru")
    }

    private fun firstRow(): List<String> =
        composeRule
            .onNodeWithContentDescription("Row 1", substring = true)
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]

    private companion object {
        val sampleExercise =
            CodeExercise(
                difference = 2,
                rows =
                    listOf("3F2A" to "3F2A", "91C4" to "91D4", "07BE" to "07BE", "E5D0" to "E5D0"),
            )
    }
}
