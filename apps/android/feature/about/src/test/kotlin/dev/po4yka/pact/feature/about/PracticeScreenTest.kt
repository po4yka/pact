// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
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

        composeRule.onNodeWithText("Sample reply").assertIsDisplayed()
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

        composeRule.onNodeWithText("Sample codes").assertIsDisplayed()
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

        composeRule.onNodeWithText("Пример ответа").assertIsDisplayed()
        composeRule.onNodeWithText("Запрос подтверждён").performClick()
        composeRule.onNodeWithText("Ваш ответ: Запрос подтверждён").assertIsDisplayed()
        capture("requests_answered_ru")
    }

    @Test
    fun rowsKeepTheirPositionAndTheirValuesDuringTheHighlight() {
        composeRule.setContent { PactTheme { ContactPractice(newExercise = { sampleExercise }) } }
        val rows =
            (1..4).map { composeRule.onNodeWithContentDescription("Row $it", substring = true) }
        val bounds = rows.map { it.fetchSemanticsNode().boundsInRoot }
        val labels = rows.map {
            it.fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        }
        composeRule.mainClock.autoAdvance = false
        composeRule
            .onNodeWithText("All rows match")
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.advanceTimeUntil(timeoutMillis = 500) {
            composeRule.onNodeWithText("Check the explanation").isDisplayed()
        }
        repeat(12) {
            composeRule.mainClock.advanceTimeByFrame()
            rows.forEachIndexed { index, row ->
                val node = row.assertHasNoClickAction().fetchSemanticsNode()
                assertEquals(bounds[index], node.boundsInRoot)
                assertEquals(labels[index], node.config[SemanticsProperties.ContentDescription])
            }
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithText("Correct answer: Row 2").assertIsDisplayed()
        composeRule.onNodeWithText("New codes").performScrollTo().performClick()
        composeRule.onNodeWithText("All rows match").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h470dp")
    fun smallWindowShowsTheExplanationAndReturnsToTheQuestion() {
        composeRule.setContent { PactTheme { ContactPractice(newExercise = { sampleExercise }) } }
        composeRule
            .onNodeWithContentDescription("Row 1", substring = true)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithText("Check the explanation").assertDoesNotExist()
        composeRule.onNodeWithText("Rows marked: 1 of 4").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("The codes are different").performScrollTo().performClick()
        composeRule.onNodeWithText("Row 1").performClick()
        composeRule.onNodeWithText("Check the explanation").assertIsDisplayed()
        composeRule.onNodeWithText("New codes").performScrollTo().performClick()
        composeRule.onNodeWithText("Compare two codes").assertIsDisplayed()
    }

    @Test
    fun eachReplyKeepsTheQuestionUntilAnExplicitAdvance() {
        composeRule.setContent { PactTheme { RequestPractice() } }
        val answers =
            listOf(
                "Request declined",
                "Deadline passed",
                "Reply could not be verified",
                "Outcome unknown",
                "Request approved",
            )
        answers.forEachIndexed { index, answer ->
            val question = composeRule.onNodeWithText("What can you conclude?")
            val bounds = question.fetchSemanticsNode().boundsInRoot
            composeRule.onNodeWithText(answer).performClick()
            composeRule.onNodeWithText("Correct").assertIsDisplayed()
            assertEquals(bounds, question.fetchSemanticsNode().boundsInRoot)
            composeRule.onNodeWithText("Example ${index+1} of 5").assertIsDisplayed()
            composeRule
                .onNodeWithText(if (index == answers.lastIndex) "Start again" else "Next example")
                .performClick()
        }
        composeRule.onNodeWithText("Example 1 of 5").assertIsDisplayed()
        composeRule.onNodeWithText("Correct").assertDoesNotExist()
    }

    @Test
    fun eachPossibleMismatchAndEqualCodesStartWithAFreshChoice() {
        val cases = listOf(1, 2, 3, 4, null)
        var index = 0
        composeRule.setContent {
            PactTheme { ContactPractice(newExercise = { CodeExercise(cases[index]) }) }
        }
        cases.forEachIndexed { position, row ->
            composeRule.onNodeWithText("Correct").assertDoesNotExist()
            if (row == null) composeRule.onNodeWithText("All rows match").performClick()
            else {
                composeRule.onNodeWithText("Rows marked: 0 of 4").assertExists()
                composeRule
                    .onNodeWithContentDescription("Row $row", substring = true)
                    .performClick()
                composeRule.onNodeWithText("Rows marked: 1 of 4").assertExists()
                composeRule.onNodeWithText("The codes are different").performClick()
                composeRule.onNodeWithText("Row $row").performClick()
            }
            composeRule.onNodeWithText("Correct").assertIsDisplayed()
            if (position < cases.lastIndex) {
                index++
                composeRule.onNodeWithText("New codes").performScrollTo().performClick()
            }
        }
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h470dp")
    fun largeTypeKeepsTheFeedbackReachable() {
        RuntimeEnvironment.setFontScale(2f)
        composeRule.setContent { PactTheme { ContactPractice(newExercise = { sampleExercise }) } }
        composeRule.onNodeWithText("Все строки совпадают").performScrollTo().performClick()
        composeRule.onNodeWithText("Посмотрите пояснение").assertIsDisplayed()
        composeRule.onNodeWithText("Новые коды").performScrollTo().performClick()
        composeRule.onNodeWithText("Сверьте два кода").assertIsDisplayed()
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
