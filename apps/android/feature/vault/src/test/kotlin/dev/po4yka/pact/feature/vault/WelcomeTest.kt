// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h780dp")
class WelcomeTest {
    @get:Rule val compose = createComposeRule()
    private val step = mutableStateOf<WelcomeStep?>(WelcomeStep.Meet)
    private var lesson = WelcomeLesson(WelcomeStep.Meet)
    private var exercise: WelcomePractice? = null
    private lateinit var back: OnBackPressedDispatcher

    @Test
    fun onlyAnEmptyStoreStartsTheGuide() {
        val empty = VaultUiState(entry = VaultEntry.CREATE)
        val page = WelcomeStep.Meet
        assertTrue(empty.offersHelp)
        assertTrue(VaultUiState(entry = VaultEntry.RESUME).offersHelp)
        assertTrue(!VaultUiState(entry = VaultEntry.UNLOCK).offersHelp)
        assertTrue(VaultUiState(error = PactErrorCategory.STORAGE_FAILURE).offersHelp)
        assertEquals(page, empty.welcome(page))
        assertNull(empty.welcome(null))
        assertNull(VaultUiState().welcome(page))
        assertNull(VaultUiState(entry = VaultEntry.RESUME).welcome(page))
        assertNull(VaultUiState(entry = VaultEntry.UNLOCK).welcome(page))
        assertNull(empty.copy(operation = VaultOperation.CHECK).welcome(page))
        assertNull(empty.copy(error = PactErrorCategory.STORAGE_FAILURE).welcome(page))
        assertNull(empty.copy(needsReconciliation = true).welcome(page))
    }

    @Test
    fun onlyTheFirstVaultCheckCoversTheVaultScreen() {
        val state = mutableStateOf(VaultUiState())
        val guide = WelcomeGuide()
        var covered = false
        compose.setContent {
            PactTheme(darkTheme = false) {
                WelcomeOrVault(guide, state.value, WelcomeActions({}, { covered = it })) {
                    Text("Vault screen")
                }
            }
        }
        compose.onNodeWithText("Vault screen").assertDoesNotExist()
        compose.runOnIdle { assertTrue(covered) }
        state.value = VaultUiState(entry = VaultEntry.CREATE)
        compose.onNodeWithText("Vault screen").assertDoesNotExist()
        state.value = VaultUiState()
        compose.onNodeWithText("Vault screen").assertDoesNotExist()
        state.value = VaultUiState(entry = VaultEntry.UNLOCK)
        compose.onNodeWithText("Vault screen").assertIsDisplayed()
        state.value = VaultUiState()
        compose.onNodeWithText("Vault screen").assertIsDisplayed()
        compose.runOnIdle { assertTrue(!covered) }
    }

    private fun show(dark: Boolean = false, mode: String? = null) {
        compose.setContent {
            val view = LocalView.current
            SideEffect {
                back =
                    checkNotNull(view.findViewTreeOnBackPressedDispatcherOwner())
                        .onBackPressedDispatcher
            }
            PactTheme(darkTheme = dark) {
                step.value?.let { page ->
                    Welcome(
                        page,
                        lesson.playback,
                        { value ->
                            if (value != null) lesson = lesson.move(value)
                            step.value = value
                        },
                        { exercise = it },
                        mode = mode,
                    )
                }
            }
        }
    }

    private fun capture(name: String) {
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/welcome_$name.png")
    }

    private fun click(text: String) {
        compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
    }

    @Test
    fun showingTheModeDoesNotMoveTheHeadline() {
        val mode = "Local mode. You can practise and preview a draft. Exchange is off."
        compose.mainClock.autoAdvance = false
        show(mode = mode)
        val heading = compose.onNodeWithContentDescription("Meet. Compare. Decide.")
        compose.mainClock.advanceTimeBy(2200)
        compose.onNodeWithText(mode).assertDoesNotExist()
        val position = heading.fetchSemanticsNode().boundsInRoot.top
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText(mode).assertIsDisplayed()
        assertEquals(position, heading.fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    @Test
    fun aTapOverTheFutureVaultButtonOnlyEndsTheOpening() {
        show()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(300)
        compose.onRoot().performTouchInput { click(percentOffset(0.5f, 0.91f)) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals(WelcomeStep.Ready, step.value)
        compose.mainClock.advanceTimeBy(2600)
        assertEquals(WelcomeStep.Ready, step.value)
        assertNull(exercise)
        compose.onNodeWithText("Go to vault").assertIsDisplayed()
    }

    @Test
    fun timedOpeningRevealsBothActionsAfterAllThreeWords() {
        show()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(550)
        assertEquals(WelcomeStep.Meet, step.value)
        compose.onNodeWithText("Go to vault").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(900)
        assertEquals(WelcomeStep.Compare, step.value)
        compose.onNodeWithText("See an example").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(850)
        assertEquals(WelcomeStep.Decide, step.value)
        compose.onNodeWithText("See an example").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(1050)
        assertEquals(WelcomeStep.Ready, step.value)
        compose.mainClock.autoAdvance = true
        capture("ready")
        compose.onNodeWithText("Go to vault").performClick()
        compose.runOnIdle {
            assertNull(step.value)
            assertNull(exercise)
        }
    }

    @Test
    fun pauseKeepsTheCurrentSceneAndBackMovesOnlyOneScene() {
        step.value = WelcomeStep.Ready
        show()
        click("See an example")
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2400)
        click("Pause")
        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(12000)
        compose.onNodeWithText("Familiar voice.").assertIsDisplayed()
        click("Play")
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(6000)
        compose.runOnIdle { assertEquals(WelcomeStep.Pair, step.value) }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("in person.").assertIsDisplayed()
        compose.runOnIdle { back.onBackPressed() }
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("Real request?").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("See an example").assertIsDisplayed()
    }

    @Test
    fun pausingBeforeTheLockClosesKeepsTheFirstPoseAndItsRemainingDelay() {
        step.value = WelcomeStep.Request
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeBy(100)
        click("Pause")
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val progress = lesson.playback
        assertEquals(0f, progress.cue)
        assertTrue(progress.elapsed in 60L..160L)
        val elapsed = progress.elapsed
        compose.mainClock.advanceTimeBy(10000)
        assertEquals(0f, progress.cue)
        assertEquals(elapsed, progress.elapsed)
        click("Play")
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        compose.onNodeWithText("Pause").assertIsDisplayed()
        val remaining = WelcomeStep.Request.cues.first() - progress.elapsed
        compose.mainClock.advanceTimeBy(remaining - 32)
        assertEquals(0f, progress.cue)
        compose.mainClock.advanceTimeBy(48)
        assertEquals("elapsed ${progress.elapsed} after resuming at $elapsed", 1f, progress.cue)
        for (cue in 2..5) {
            compose.mainClock.advanceTimeBy(WelcomeStep.Request.cues[cue - 1])
            assertEquals(cue.toFloat(), progress.cue)
        }
    }

    @Test
    fun aPausedLessonKeepsItsTimeAndPoseWhenTheScreenReturns() {
        step.value = WelcomeStep.Request
        show()
        compose.mainClock.advanceTimeBy(1100)
        click("Pause")
        compose.waitForIdle()
        val ticks = lesson.playback.ticks
        val cue = checkNotNull(lesson.playback.cue)
        assertTrue(ticks in 1..159)
        assertTrue(cue > 0f)
        step.value = null
        compose.waitForIdle()
        compose.onNodeWithText("Play").assertDoesNotExist()
        step.value = WelcomeStep.Request
        compose.mainClock.advanceTimeBy(10000)
        compose.onNodeWithText("Play").assertIsDisplayed()
        assertEquals(ticks, lesson.playback.ticks)
        assertEquals(cue, lesson.playback.cue)
        click("Play")
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.mainClock.advanceTimeBy((160 - ticks) * 50L + 100)
        compose.runOnIdle {
            assertEquals(
                "resumed at $ticks, now ${lesson.playback.ticks}",
                WelcomeStep.Reply,
                step.value,
            )
        }
    }

    @Test
    fun outgoingActionsLeaveAccessibilityBeforeNavigationAppears() {
        step.value = WelcomeStep.Ready
        show()
        compose.mainClock.autoAdvance = false
        click("See an example")
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        assertEquals(WelcomeStep.Call, step.value)
        compose.onNodeWithText("See an example").assertDoesNotExist()
        compose.onNodeWithText("Go to vault").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("Pause").assertIsDisplayed()
        compose.onNodeWithText("Go to vault").assertIsDisplayed()
        compose
            .onNodeWithContentDescription("Back")
            .performSemanticsAction(SemanticsActions.OnClick)
        repeat(2) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        assertEquals(WelcomeStep.Ready, step.value)
        compose.onNodeWithText("Pause").assertDoesNotExist()
        compose.onNodeWithContentDescription("Next scene").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400)
        compose.onNodeWithText("See an example").assertIsDisplayed()
    }

    @Test
    fun selectingAnExerciseDoesNotWaitForAnExitAnimation() {
        step.value = WelcomeStep.Practice
        show()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(2000)
        click("Read a sample reply")
        assertEquals(WelcomePractice.Replies, exercise)
        assertNull(step.value)
    }

    @Test
    fun automaticStoryStopsAtTheExerciseChoice() {
        step.value = WelcomeStep.Call
        show()
        compose.mainClock.advanceTimeBy(43000)
        compose.onNodeWithText("Try sample codes").assertIsDisplayed()
        capture("practice")
        assertNull(exercise)
        compose.onNodeWithText("Read a sample reply").performClick()
        compose.runOnIdle {
            assertEquals(WelcomePractice.Replies, exercise)
            assertNull(step.value)
        }
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h780dp")
    fun pausedScenesAllowManualNavigation() {
        step.value = WelcomeStep.Call
        compose.mainClock.autoAdvance = false
        show(dark = true)
        compose.mainClock.advanceTimeBy(624)
        click("Пауза")
        compose.mainClock.autoAdvance = true
        repeat(WelcomeStep.sceneCount) { index ->
            if (index == 0) capture("call_ru_dark")
            if (index == 3) capture("reply_ru_dark")
            compose
                .onNodeWithContentDescription("Следующая сцена")
                .performSemanticsAction(SemanticsActions.OnClick)
        }
        compose.onNodeWithText("Сравнить учебные коды").performClick()
        compose.runOnIdle { assertEquals(WelcomePractice.Codes, exercise) }
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h470dp")
    fun largeTypeStillReachesEveryAction() {
        RuntimeEnvironment.setFontScale(2f)
        step.value = WelcomeStep.Ready
        show()
        compose.onNodeWithText("Разобрать пример").performScrollTo().performClick()
        compose.onNodeWithText("Пауза").performScrollTo().performClick()
        repeat(WelcomeStep.sceneCount) {
            compose.onNodeWithContentDescription("Следующая сцена").performScrollTo().performClick()
        }
        compose.onNodeWithText("Сравнить учебные коды").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Разобрать пример ответа").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("К хранилищу").performScrollTo().assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h780dp")
class WelcomeDrawingTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun comparisonAndTransferKeepThePhonesInPlace() {
        compose.setContent {
            PactTheme(darkTheme = false) {
                Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                    WelcomeDrawing(WelcomeStep.Pair) {
                        WelcomeFrame(WelcomePose(WelcomeStep.Pair, 3f))
                    }
                    WelcomeDrawing(WelcomeStep.Pair) {
                        WelcomeFrame(WelcomePose(WelcomeStep.Pair, 5f))
                    }
                    for (page in listOf(WelcomeStep.Request, WelcomeStep.Reply)) {
                        WelcomeDrawing(page) { WelcomeFrame(WelcomePose(page, 2f)) }
                        WelcomeDrawing(page) { WelcomeFrame(WelcomePose(page, 3f)) }
                        WelcomeDrawing(page) { WelcomeFrame(WelcomePose(page, 5f)) }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/welcome_transfers.png")
    }

    @Test
    fun everyHandoffHasAnIntermediateVectorFrame() {
        compose.setContent {
            PactTheme(darkTheme = false) {
                Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                    for (page in
                        WelcomeStep.entries.filter {
                            it != WelcomeStep.Decide && it.next != null
                        }) {
                        val next = checkNotNull(page.next)
                        WelcomeDrawing(next) {
                            WelcomeFrame.between(
                                WelcomePose(page, page.cues.size.toFloat()),
                                WelcomePose(next),
                                0.5f,
                            )
                        }
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/welcome_transitions.png")
    }
}
