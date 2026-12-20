// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultOverviewTest {
    @get:Rule val compose = createComposeRule()
    private val current = VaultStatus(4uL, "Personal", 2uL, 1uL)

    @Test
    @Config(qualifiers = "w840dp-h690dp")
    fun resizingPreservesTheDetailAndBackReturnsToTheSameOverview() {
        val width = mutableStateOf(840.dp)
        lateinit var systemBack: OnBackPressedDispatcher
        compose.setContent {
            val view = LocalView.current
            SideEffect {
                systemBack =
                    checkNotNull(view.findViewTreeOnBackPressedDispatcherOwner())
                        .onBackPressedDispatcher
            }
            PactTheme {
                Box(Modifier.width(width.value)) {
                    VaultContent(VaultUiState(status = current), null, {}, {}) {
                        VaultSettings(it, null, null, VaultActions({}, {}, {}, {}))
                    }
                }
            }
        }
        compose.onNodeWithText("Save name").assertIsDisplayed()
        compose
            .onNodeWithText("Key for incoming requests")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Open on this device").assertIsDisplayed()
        compose.onNodeWithText("Recipient key generation 2").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_tablet.png")
        width.value = 360.dp
        compose.onNodeWithText("Open on this device").assertDoesNotExist()
        compose.onNodeWithText("Recipient key generation 2").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.runOnIdle { systemBack.onBackPressed() }
        compose.onNodeWithText("Open on this device").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w673dp-h841dp-xxhdpi")
    fun foldableInnerPortraitOverview() = checkOverview("vault_fold_inner_portrait")

    @Test
    @Config(qualifiers = "w841dp-h673dp-xxhdpi")
    fun foldableInnerLandscapeOverview() = checkOverview("vault_fold_inner_landscape")

    @Test
    @Config(qualifiers = "w360dp-h748dp-xxhdpi")
    fun foldableCoverOverview() = checkOverview("vault_fold_cover")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xxhdpi")
    fun tabletLandscapeOverview() = checkOverview("vault_tablet_landscape")

    @Test
    @Config(qualifiers = "w800dp-h1280dp-xxhdpi")
    fun tabletPortraitOverview() = checkOverview("vault_tablet_portrait")

    private fun checkOverview(file: String) {
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultContent(VaultUiState(status = current), null, {}, {}) {
                    VaultSettings(it, null, null, VaultActions({}, {}, {}, {}))
                }
            }
        }
        compose.onNodeWithText("Key for incoming requests").assertIsDisplayed()
        compose.onRoot().assertAccessible(exemptDisabledText = true)
        compose.onRoot().captureRoboImage("src/test/screenshots/$file.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h780dp")
    fun theOverviewUsesTheLastSnapshotAndOffersAFeedbackPreference() {
        val feedback = mutableStateOf(true)
        compose.setContent {
            PactTheme(darkTheme = true) {
                VaultContent(VaultUiState(status = current, reconciled = true), null, {}, {}) {
                    VaultSettings(
                        it,
                        null,
                        null,
                        VaultActions({}, {}, {}, {}),
                        reconciled = true,
                        hapticsEnabled = feedback.value,
                        onHapticsChange = { enabled -> feedback.value = enabled },
                    )
                }
            }
        }
        compose.onNodeWithText("Key generation 4").assertIsDisplayed()
        compose.onNodeWithText("Key generation 2").assertIsDisplayed()
        compose.onNodeWithText("Review the current name", substring = true).assertIsDisplayed()
        val option = compose.onNodeWithText("Haptic feedback")
        option.assertIsOn()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/vault_recovered_dark.png")
        option.performScrollTo().performClick()
        option.assertIsOff()
        compose.onNodeWithText("Vault name").performScrollTo().performClick()
        compose.onNodeWithText("Personal").assertIsSelected()
        compose.onNodeWithContentDescription("Back to vault").performClick()
        option.assertIsOff()
    }
}
