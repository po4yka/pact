// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The navigation suite in a right-to-left locale without texts (Hebrew) for each width class of
 * docs/DESIGN.md §9.1, so the labels are the English texts. One test covers the Arabic texts.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavigationRtlTest {
    init {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager)
            .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "iw-ldrtl-w360dp-h800dp")
    fun compactWidthShowsTheBarFromRightToLeft() =
        checkRtl("bar", NavigationSuiteType.NavigationBar)

    @Test
    @Config(qualifiers = "iw-ldrtl-w673dp-h841dp")
    fun mediumWidthShowsTheRailAtTheRightEdge() =
        checkRtl("medium_rail", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "iw-ldrtl-w1280dp-h800dp-xhdpi")
    fun expandedWidthShowsTheRailAtTheRightEdge() =
        checkRtl("expanded_rail", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h800dp-xxhdpi")
    fun theArabicLabelsNameTheTabs() {
        compose.setContent {
            PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} }
        }
        val requests = if (TRIAL_AVAILABLE) "الطلبات" else "الأمثلة"
        compose.onNode(hasText(requests) and hasClickAction()).assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    private fun checkRtl(file: String, suite: NavigationSuiteType) {
        var direction: LayoutDirection? = null
        compose.setContent {
            direction = LocalLayoutDirection.current
            PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} }
        }
        compose.waitForIdle()
        assertEquals(LayoutDirection.Rtl, direction)
        compose.assertNavigationSuite(suite, LayoutDirection.Rtl)
        compose
            .onNode(hasText(requestsTab) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText(requestsTab) and hasClickAction()).assertIsSelected()
        compose.onNodeWithText("Read a reply").assertIsDisplayed()
        compose.assertNavigationSuite(suite, LayoutDirection.Rtl)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/navigation_rtl_$file.png")
    }
}
