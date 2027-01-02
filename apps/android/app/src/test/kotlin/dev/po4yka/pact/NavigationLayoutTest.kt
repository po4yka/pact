// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.adaptive.HingeInfo
import androidx.compose.material3.adaptive.Posture
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.designsystem.WindowFold
import org.junit.Assert.assertEquals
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
    @Config(qualifiers = "w840dp-h720dp-mdpi")
    fun windowGeometryTracksPostureRailAndReadingDirection() {
        val window = WindowSizeClass.BREAKPOINTS_V2.computeWindowSizeClass(840f, 720f)
        var hinge by mutableStateOf(HingeInfo(Rect(380f, 0f, 400f, 720f), true, true, false, false))
        var direction by mutableStateOf(LayoutDirection.Ltr)
        var local: WindowFold? = null
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                PactTheme {
                    PactNavDisplay(
                        onLeaveVault = {},
                        adaptiveInfo = WindowAdaptiveInfo(window, Posture(false, listOf(hinge))),
                    ) {
                        local = PactTheme.contentFold
                    }
                }
            }
        }
        compose.runOnIdle { assertEquals(null, local) }
        hinge = HingeInfo(hinge.bounds, true, true, false, true)
        compose.runOnIdle { assertEquals(WindowFold(true, 300.dp, 320.dp), local) }
        direction = LayoutDirection.Rtl
        compose.runOnIdle { assertEquals(WindowFold(true, 360.dp, 380.dp), local) }
        hinge = HingeInfo(Rect(0f, 350f, 840f, 350f), false, false, true, false)
        compose.waitForIdle()
        compose.assertNavigationSuite(NavigationSuiteType.NavigationBar, LayoutDirection.Rtl)
        compose.runOnIdle { assertEquals(WindowFold(false, 350.dp, 350.dp), local) }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun compactWindowShowsTheNavigationBar() {
        checkLayout("bar", NavigationSuiteType.NavigationBar)
        compose.onNodeWithContentDescription("How Pact works").performClick()
        compose.onNodeWithText(contactsTab).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(3300)
        compose.onNodeWithText("See an example").performClick()
        repeat(5) { compose.onNodeWithContentDescription("Next scene").performClick() }
        compose.onNodeWithText("Try sample codes").performClick()
        compose.onNodeWithText("Compare two codes").assertIsDisplayed()
        compose.onNode(hasText(contactsTab) and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("Vault").performClick()
        compose.onNodeWithText("See an example").assertDoesNotExist()
        compose.onNodeWithContentDescription("How Pact works").performClick()
        compose.mainClock.advanceTimeBy(3300)
        compose.onNodeWithText("See an example").performClick()
        compose.mainClock.advanceTimeBy(42000)
        compose.onNodeWithText("Read a sample reply").performClick()
        compose.onNodeWithText("Read a reply").assertIsDisplayed()
        compose.onNode(hasText(requestsTab) and hasClickAction()).assertIsSelected()
    }

    @Test
    @Config(qualifiers = "w840dp-h720dp")
    fun wideWindowShowsTheNavigationRail() = checkLayout("rail", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w800dp-h360dp")
    fun compactHeightWindowShowsTheNavigationBar() {
        compose.setContent { PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} } }
        compose.onNodeWithText(requestsTab).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Read a reply").assertIsDisplayed()
        compose.assertNavigationSuite(NavigationSuiteType.NavigationBar)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/navigation_compact_height.png")
    }

    /** A phone in landscape: the width is expanded, but the compact height gives a bar (#172). */
    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun landscapePhoneShowsTheNavigationBar() {
        compose.setContent { PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} } }
        compose.waitForIdle()
        compose.assertNavigationSuite(NavigationSuiteType.NavigationBar)
        compose.onRoot().assertAccessible()
    }

    /**
     * A foldable in the tabletop posture gets a bar. The same window without the posture gets a
     * rail.
     */
    @Test
    @Config(qualifiers = "w841dp-h673dp")
    fun tabletopPostureShowsTheNavigationBar() {
        val window = WindowSizeClass.BREAKPOINTS_V2.computeWindowSizeClass(841f, 673f)
        var tabletop by mutableStateOf(true)
        compose.setContent {
            PactTheme(darkTheme = false) {
                PactNavDisplay(
                    onLeaveVault = {},
                    adaptiveInfo = WindowAdaptiveInfo(window, Posture(isTabletop = tabletop)),
                ) {}
            }
        }
        compose.waitForIdle()
        compose.assertNavigationSuite(NavigationSuiteType.NavigationBar)
        compose.onRoot().assertAccessible()

        tabletop = false
        compose.waitForIdle()
        compose.assertNavigationSuite(NavigationSuiteType.NavigationRail)
    }

    @Test
    @Config(qualifiers = "ru-rRU-w360dp-h800dp")
    fun russianPracticeShowsTheDecisionAndRestartsTheComparison() {
        compose.setContent {
            PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} }
        }
        compose
            .onNodeWithText(if (TRIAL_AVAILABLE) "Запросы" else "Примеры")
            .performSemanticsAction(SemanticsActions.OnClick)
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
        compose.onNodeWithText(if (TRIAL_AVAILABLE) "Контакты" else "Коды").performClick()
        compose.onNodeWithText("Все строки совпадают").performScrollTo().performClick()
        compose.onNodeWithText("Новые коды").performScrollTo().performClick()
        compose.onNodeWithText("Все строки совпадают").performScrollTo().assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun switchingAndInterruptingTabsNeverComposesTwoExercisesAtOnce() {
        compose.setContent { PactTheme { PactNavDisplay(onLeaveVault = {}) {} } }
        compose.onNodeWithText(requestsTab).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Read a reply").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.mainClock.autoAdvance = false
        for ((tab, title, previous) in
            listOf(
                Triple(contactsTab, "Compare two codes", "Read a reply"),
                Triple(requestsTab, "Read a reply", "Compare two codes"),
                Triple(contactsTab, "Compare two codes", "Read a reply"),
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

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun theLockShortcutOpensTheVaultFromAnotherDestination() {
        val requests = mutableIntStateOf(0)
        var leaves = 0
        compose.setContent {
            PactTheme {
                PactNavDisplay(onLeaveVault = { leaves++ }, vaultRequests = requests.intValue) {}
            }
        }
        compose.onNodeWithText(requestsTab).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText(requestsTab) and hasClickAction()).assertIsSelected()
        assertEquals(1, leaves)

        requests.intValue++
        compose.waitForIdle()

        compose.onNode(hasText("Vault") and hasClickAction()).assertIsSelected()
        assertEquals(1, leaves)
    }

    /** Requests has no list of contacts, thus it opens the destination that has one. */
    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun requestsCanOpenTheContacts() {
        val requests = mutableIntStateOf(0)
        compose.setContent {
            PactTheme { PactNavDisplay(onLeaveVault = {}, contactRequests = requests.intValue) {} }
        }
        compose.onNodeWithText(requestsTab).performSemanticsAction(SemanticsActions.OnClick)
        requests.intValue++
        compose.waitForIdle()
        compose.onNode(hasText(contactsTab) and hasClickAction()).assertIsSelected()
    }

    private fun checkLayout(file: String, suite: NavigationSuiteType) =
        checkLayout(compose, file, suite)
}
