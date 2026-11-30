// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProfileId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutContentTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun theScreenShowsTheVersionAndEachProfileFromTheCore() {
        composeRule.setContent { LoadedContent(darkTheme = false) }

        composeRule.onNodeWithText("0.1.0").assertIsDisplayed()
        for (profile in sampleCoreInfo.profiles) {
            composeRule.onNodeWithText(profile.id.value).assertIsDisplayed()
        }
    }

    @Test
    fun theLightScreenAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { LoadedContent(darkTheme = false) }

        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_loaded_light.png")
    }

    @Test
    fun theDarkScreenAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { LoadedContent(darkTheme = true) }

        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_loaded_dark.png")
    }

    @Test
    fun theScreenWithLargeTextAgreesWithItsRecordedScreenshot() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides
                    Density(density = density.density, fontScale = LARGE_FONT_SCALE),
            ) {
                LoadedContent(darkTheme = false)
            }
        }

        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_loaded_large_text.png")
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun theScreenInAnExpandedWindowAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { LoadedContent(darkTheme = false) }

        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_loaded_expanded.png")
    }

    @Test
    fun aClickOnAProfileOpensThatProfile() {
        val opened = mutableListOf<ProfileId>()
        composeRule.setContent {
            LoadedContent(darkTheme = false, onOpenProfile = { opened += it })
        }

        composeRule.onNodeWithText("Pact-Vault-1").performClick()

        assertEquals(listOf(ProfileId("Pact-Vault-1")), opened)
    }

    @Test
    fun aFailureShowsItsMessageAndNoDataOfTheCore() {
        var retries = 0
        composeRule.setContent {
            PactTheme(darkTheme = false) {
                AboutContent(
                    uiState = AboutUiState.Failed(PactErrorCategory.INTERNAL_FAILURE),
                    onOpenProfile = {},
                    onRetry = { retries += 1 },
                )
            }
        }

        composeRule
            .onNodeWithText("Pact had an internal error. The operation has no result.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("0.1.0").assertDoesNotExist()
        composeRule.onNodeWithText("Try again").performClick()

        assertEquals(1, retries)
    }

    @Composable
    private fun LoadedContent(darkTheme: Boolean, onOpenProfile: (ProfileId) -> Unit = {}) {
        PactTheme(darkTheme = darkTheme) {
            AboutContent(
                uiState = AboutUiState.Loaded(sampleCoreInfo),
                onOpenProfile = onOpenProfile,
                onRetry = {},
            )
        }
    }

    private companion object {
        /** The largest font scale of the system settings. */
        const val LARGE_FONT_SCALE = 2f
    }
}
