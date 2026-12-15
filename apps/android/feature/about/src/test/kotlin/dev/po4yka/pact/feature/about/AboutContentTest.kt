// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProfileId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        for ((index, profile) in sampleCoreInfo.profiles.withIndex()) {
            composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(index + 3)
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
        checkLastRow("320")
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun theLastProfileFitsAt360dp() = checkLargeScreen("360")

    @Test
    @Config(qualifiers = "w411dp-h800dp")
    fun theLastProfileFitsAt411dp() = checkLargeScreen("411")

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun theLastProfileFitsAt840dp() = checkLargeScreen("840")

    @Test
    fun anUnknownProfileOffersTheListInsteadOfAnotherLoad() {
        var returns = 0
        composeRule.setContent {
            PactTheme {
                ProfileContent(
                    ProfileUiState.UnknownProfile,
                    { error("Unexpected retry") },
                    { returns++ },
                )
            }
        }
        composeRule.onNodeWithText("Try again").assertDoesNotExist()
        composeRule.onNodeWithText("Back to profiles").performClick()
        assertEquals(1, returns)
    }

    private fun checkLargeScreen(width: String) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, LARGE_FONT_SCALE),
            ) {
                LoadedContent(darkTheme = false)
            }
        }
        checkLastRow(width)
    }

    private fun checkLastRow(width: String) {
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(5)
        val name =
            composeRule.onNodeWithText("Pact-Vault-1", useUnmergedTree = true).assertIsDisplayed()
        val status =
            composeRule
                .onNodeWithText("Implemented candidate", useUnmergedTree = true)
                .assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        val action =
            name.fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
        checkNotNull(action?.action).invoke(layouts)
        assertEquals(1, layouts.single().lineCount)
        val layout = layouts.single()
        assertFalse(
            "Layout ${layout.size}, content ${layout.multiParagraph.width} x ${layout.multiParagraph.height}",
            layout.hasVisualOverflow,
        )
        check(
            status.fetchSemanticsNode().boundsInRoot.top >=
                name.fetchSemanticsNode().boundsInRoot.bottom,
        )
        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_last_$width.png")
    }

    @Test
    fun theProfileErrorOffersAnExplicitRetry() {
        var retries = 0
        composeRule.setContent {
            PactTheme {
                ProfileContent(
                    ProfileUiState.Failed(PactErrorCategory.STORAGE_FAILURE),
                    onRetry = { retries++ },
                    onBack = { error("Unexpected navigation") },
                )
            }
        }
        composeRule.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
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

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(5)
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
