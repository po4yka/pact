// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.feature.vault.VaultScreen
import dev.po4yka.pact.feature.vault.VaultViewModel
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Asserts that the navigation suite is [expected]: a bar in one row along the bottom edge, or a
 * rail in one column along the start edge of the root. In a [LayoutDirection.Rtl] layout the start
 * edge is the right edge, and the items of a bar go from right to left.
 */
internal fun ComposeContentTestRule.assertNavigationSuite(
    expected: NavigationSuiteType,
    direction: LayoutDirection = LayoutDirection.Ltr,
) {
    val root = onRoot().getBoundsInRoot()
    val first = onNode(hasText("Vault") and hasClickAction()).getBoundsInRoot()
    val last = onNode(hasText("Settings") and hasClickAction()).getBoundsInRoot()
    val rtl = direction == LayoutDirection.Rtl
    when (expected) {
        NavigationSuiteType.NavigationBar -> {
            assertTrue("$first is not in a bottom bar", first.top >= root.bottom - BarHeight)
            assertEquals("The items are not in one row", first.top.value, last.top.value, 1f)
            if (rtl) assertTrue("$last is not before $first", last.right <= first.left + Tolerance)
            else assertTrue("$last is not after $first", last.left >= first.right - Tolerance)
        }
        NavigationSuiteType.NavigationRail -> {
            if (rtl)
                assertTrue("$first is not in a right rail", first.left >= root.right - RailWidth)
            else assertTrue("$first is not in a left rail", first.right <= root.left + RailWidth)
            assertEquals("The items are not in one column", first.left.value, last.left.value, 1f)
            assertTrue("$last is not below $first", last.top >= first.bottom - Tolerance)
        }
        else -> fail("Unexpected suite type $expected")
    }
}

/** The tolerance of a position check. It allows for the rounding from pixels to dp. */
private val Tolerance = 1.dp
private val BarHeight = 80.dp + Tolerance
private val RailWidth = 80.dp + Tolerance

/**
 * Show the Vault destination with a failed check, check the [suite] type, and save the capture of
 * the root.
 */
internal fun checkLayout(
    compose: ComposeContentTestRule,
    file: String,
    suite: NavigationSuiteType,
) {
    val dispatcher = StandardTestDispatcher()
    val vault = VaultViewModel(dispatcher)
    vault.enterForeground { throw PactCoreException(PactErrorCategory.STORAGE_FAILURE) }
    compose.setContent {
        PactTheme(darkTheme = false) {
            PactNavDisplay(onLeaveVault = vault::lock, awaitVaultEntry = true) { welcome ->
                VaultScreen(vault, welcomeActions = welcome)
            }
        }
    }
    compose.onNode(hasText("Vault") and hasClickAction()).assertDoesNotExist()
    compose.onNodeWithText(requestsTab).assertDoesNotExist()
    compose.waitUntil(timeoutMillis = 5000) {
        dispatcher.scheduler.runCurrent()
        compose.onAllNodesWithText("Check again").fetchSemanticsNodes().size == 1
    }
    compose.onNode(hasText("Vault") and hasClickAction()).assertIsSelected()
    compose.onNodeWithText(requestsTab).assertIsDisplayed()
    compose.onNodeWithText("Check again").assertIsDisplayed()
    compose.assertNavigationSuite(suite)
    compose.onRoot().assertAccessible()
    compose.onRoot().captureRoboImage("src/test/screenshots/navigation_$file.png")
}

/** The window sizes of foldable and tablet devices (docs/DESIGN.md §9.1). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WindowMatrixTest {
    init {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager)
            .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w673dp-h841dp")
    fun foldableInnerPortraitVault() =
        checkLayout(compose, "fold_inner_portrait_vault", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w841dp-h673dp")
    fun foldableInnerLandscapeVault() =
        checkLayout(compose, "fold_inner_landscape_vault", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w360dp-h748dp")
    fun foldableCoverVault() =
        checkLayout(compose, "fold_cover_vault", NavigationSuiteType.NavigationBar)

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletLandscapeVault() =
        checkLayout(compose, "tablet_landscape_vault", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun tabletPortraitVault() =
        checkLayout(compose, "tablet_portrait_vault", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w673dp-h841dp")
    fun foldableInnerPortraitRequests() =
        checkRequests("fold_inner_portrait_requests", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w841dp-h673dp")
    fun foldableInnerLandscapeRequests() =
        checkRequests("fold_inner_landscape_requests", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w360dp-h748dp")
    fun foldableCoverRequests() =
        checkRequests("fold_cover_requests", NavigationSuiteType.NavigationBar)

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletLandscapeRequests() =
        checkRequests("tablet_landscape_requests", NavigationSuiteType.NavigationRail)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun tabletPortraitRequests() =
        checkRequests("tablet_portrait_requests", NavigationSuiteType.NavigationRail)

    private fun checkRequests(file: String, suite: NavigationSuiteType) {
        compose.setContent { PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} } }
        compose
            .onNode(hasText(requestsTab) and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText(requestsTab) and hasClickAction()).assertIsSelected()
        compose.waitForIdle()
        compose.assertNavigationSuite(suite)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/navigation_$file.png")
    }
}

internal val requestsTab = if (TRIAL_AVAILABLE) "Requests" else "Examples"
internal val contactsTab = if (TRIAL_AVAILABLE) "Contacts" else "Codes"
