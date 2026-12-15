// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(5)
        composeRule.onNodeWithText("0.1.0").assertIsDisplayed()
        for ((index, profile) in sampleCoreInfo.profiles.withIndex()) {
            composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(index + 2)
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
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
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
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        val name =
            composeRule.onNodeWithText("Pact-Vault-1", useUnmergedTree = true).assertIsDisplayed()
        val status =
            composeRule
                .onNodeWithText("Used in this version", useUnmergedTree = true)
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
            name.fetchSemanticsNode().boundsInRoot.top >=
                status.fetchSemanticsNode().boundsInRoot.bottom,
        )
        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_last_$width.png")
    }

    @Test
    fun backIsAvailableDuringLoadingAndAfterAnError() {
        val state = mutableStateOf<ProfileUiState>(ProfileUiState.Loading)
        var returns = 0
        composeRule.setContent {
            PactTheme {
                ProfileContent(
                    state.value,
                    onRetry = { error("Unexpected retry") },
                    onBack = { returns++ },
                )
            }
        }
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
        composeRule.runOnIdle {
            state.value = ProfileUiState.Failed(PactErrorCategory.STORAGE_FAILURE)
        }
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
        assertEquals(2, returns)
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
        val width = mutableStateOf(840.dp)
        val selection = mutableStateOf<ProfileKey?>(ProfileKey("Pact-Vault-1"))
        composeRule.setContent {
            PactTheme(darkTheme = false) {
                Box(Modifier.width(width.value)) {
                    AboutLayout(
                        selection = selection.value,
                        list = {
                            AboutContent(
                                uiState = AboutUiState.Loaded(sampleCoreInfo),
                                selection = selection.value?.let { ProfileId(it.profileId) },
                                onOpenProfile = { selection.value = ProfileKey(it.value) },
                                onRetry = {},
                            )
                        },
                        detail = { selected ->
                            ProfileContent(
                                ProfileUiState.Loaded(
                                    sampleCoreInfo.profiles.single {
                                        it.id.value == selected.profileId
                                    },
                                ),
                                onRetry = {},
                                onBack = { selection.value = null },
                            )
                        },
                    )
                }
            }
        }
        composeRule.onNodeWithText("About Pact").assertIsDisplayed()
        composeRule.onNodeWithText("Implemented candidate").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_loaded_expanded.png")
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
        composeRule.onNodeWithText("Select a profile").assertIsDisplayed()
        composeRule.onNodeWithText("Pact-Vault-1").performClick()
        composeRule.onNodeWithText("Implemented candidate").assertIsDisplayed()
        composeRule.runOnIdle { width.value = 320.dp }
        composeRule.onNodeWithText("About Pact").assertDoesNotExist()
        composeRule.onNodeWithText("Pact-Vault-1").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
        composeRule.onNodeWithText("About Pact").assertIsDisplayed()
        composeRule.onNodeWithText("Implemented candidate").assertDoesNotExist()
    }

    @Test
    fun aClickOnAProfileOpensThatProfile() {
        val opened = mutableListOf<ProfileId>()
        composeRule.setContent {
            LoadedContent(darkTheme = false, onOpenProfile = { opened += it })
        }

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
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

    private companion object {
        /** The largest font scale of the system settings. */
        const val LARGE_FONT_SCALE = 2f
    }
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
