// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.feature.vault.VaultScreen
import dev.po4yka.pact.feature.vault.VaultViewModel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationLayoutTest {
    init {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager)
            .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun compactWindowShowsTheNavigationBar() = checkLayout("bar")

    @Test
    @Config(qualifiers = "w840dp-h720dp")
    fun wideWindowShowsTheNavigationRail() = checkLayout("rail")

    @Test
    @Config(qualifiers = "ru-rRU-w360dp-h800dp")
    fun russianPracticeShowsTheDecisionAndRestartsTheComparison() {
        compose.setContent {
            PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} }
        }
        compose.onNodeWithText("Запросы").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Запрос отклонён").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/navigation_requests_ru.png")
        compose.onNodeWithText("Запрос подтверждён").performClick()
        compose.onNodeWithText("Посмотрите пояснение").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Следующий пример").performScrollTo().performClick()
        compose.onNodeWithText("Срок истёк").performScrollTo().performClick()
        compose.onNodeWithText("Верно").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onNodeWithText("Контакты").performClick()
        compose.onNodeWithText("Все строки совпадают").performScrollTo().performClick()
        compose.onNodeWithText("Новые коды").performScrollTo().performClick()
        compose.onNodeWithText("Все строки совпадают").performScrollTo().assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun switchingAndInterruptingTabsNeverComposesTwoExercisesAtOnce() {
        compose.setContent { PactTheme { PactNavDisplay(onLeaveVault = {}) {} } }
        compose.onNodeWithText("Requests").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Read a reply").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.mainClock.autoAdvance = false
        for ((tab, title, previous) in
            listOf(
                Triple("Contacts", "Compare two codes", "Read a reply"),
                Triple("Requests", "Read a reply", "Compare two codes"),
                Triple("Contacts", "Compare two codes", "Read a reply"),
            )) {
            compose.onNodeWithText(tab).performSemanticsAction(SemanticsActions.OnClick)
            repeat(4) {
                compose.mainClock.advanceTimeByFrame()
                compose
                    .onAllNodes(hasText(previous) or hasText(title), useUnmergedTree = true)
                    .assertCountEquals(1)
            }
            compose.onNodeWithText(previous, useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText(title).assertIsDisplayed()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onRoot().assertAccessible()
    }

    private fun checkLayout(file: String) {
        val dispatcher = StandardTestDispatcher()
        val vault = VaultViewModel(dispatcher)
        vault.enterForeground { throw PactCoreException(PactErrorCategory.STORAGE_FAILURE) }
        compose.setContent {
            PactTheme(darkTheme = false) {
                PactNavDisplay(onLeaveVault = vault::lock) { VaultScreen(vault) }
            }
        }
        compose.onNode(hasText("Vault") and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("About").assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 5000) {
            dispatcher.scheduler.runCurrent()
            compose.onAllNodesWithText("Check again").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("Check again").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/navigation_$file.png")
    }
}
