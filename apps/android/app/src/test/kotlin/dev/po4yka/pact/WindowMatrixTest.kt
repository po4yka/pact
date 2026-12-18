// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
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

/** Show the Vault destination with a failed check and save the capture of the root. */
internal fun checkLayout(compose: ComposeContentTestRule, file: String) {
    val dispatcher = StandardTestDispatcher()
    val vault = VaultViewModel(dispatcher)
    vault.enterForeground { throw PactCoreException(PactErrorCategory.STORAGE_FAILURE) }
    compose.setContent {
        PactTheme(darkTheme = false) {
            PactNavDisplay(onLeaveVault = vault::lock) { welcome ->
                VaultScreen(vault, welcomeActions = welcome)
            }
        }
    }
    compose.onNode(hasText("Vault") and hasClickAction()).assertIsSelected()
    compose.onNodeWithText("Requests").assertIsDisplayed()
    compose.waitUntil(timeoutMillis = 5000) {
        dispatcher.scheduler.runCurrent()
        compose.onAllNodesWithText("Check again").fetchSemanticsNodes().size == 1
    }
    compose.onNodeWithText("Check again").assertIsDisplayed()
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
    fun foldableInnerPortraitVault() = checkLayout(compose, "fold_inner_portrait_vault")

    @Test
    @Config(qualifiers = "w841dp-h673dp")
    fun foldableInnerLandscapeVault() = checkLayout(compose, "fold_inner_landscape_vault")

    @Test
    @Config(qualifiers = "w360dp-h748dp")
    fun foldableCoverVault() = checkLayout(compose, "fold_cover_vault")

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletLandscapeVault() = checkLayout(compose, "tablet_landscape_vault")

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun tabletPortraitVault() = checkLayout(compose, "tablet_portrait_vault")

    @Test
    @Config(qualifiers = "w673dp-h841dp")
    fun foldableInnerPortraitRequests() = checkRequests("fold_inner_portrait_requests")

    @Test
    @Config(qualifiers = "w841dp-h673dp")
    fun foldableInnerLandscapeRequests() = checkRequests("fold_inner_landscape_requests")

    @Test
    @Config(qualifiers = "w360dp-h748dp")
    fun foldableCoverRequests() = checkRequests("fold_cover_requests")

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun tabletLandscapeRequests() = checkRequests("tablet_landscape_requests")

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun tabletPortraitRequests() = checkRequests("tablet_portrait_requests")

    private fun checkRequests(file: String) {
        compose.setContent { PactTheme(darkTheme = false) { PactNavDisplay(onLeaveVault = {}) {} } }
        compose
            .onNode(hasText("Requests") and hasClickAction())
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasText("Requests") and hasClickAction()).assertIsSelected()
        compose.waitForIdle()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/navigation_$file.png")
    }
}
