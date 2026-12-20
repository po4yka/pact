// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.about

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProfileId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutTokenTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun theTokenRespondsToTapAndDragAndReturnsToItsOriginalShape() {
        composeRule.setContent {
            PactTheme(darkTheme = false) {
                CompositionLocalProvider(LocalRippleConfiguration provides null) {
                    AboutToken(motion = true)
                }
            }
        }
        val token = composeRule.onNodeWithContentDescription("Split Pact seal")
        fun gap(): Int {
            val pixels = token.captureToImage().toPixelMap()
            val center = pixels.height / 2
            fun inside(y: Int) = pixels[pixels.width / 2, y].red < 0.9f
            val upper = (center downTo 0).first(::inside)
            val lower = (center until pixels.height).first(::inside)
            return lower - upper - 1
        }
        composeRule.mainClock.autoAdvance = false
        val before = gap()
        assertTrue(before > 0)
        token.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.advanceTimeBy(144)
        assertTrue(gap() > before)
        composeRule.mainClock.advanceTimeBy(560)
        assertEquals(before, gap())
        token.performTouchInput {
            down(center)
            moveTo(centerRight)
        }
        composeRule.mainClock.advanceTimeBy(48)
        assertTrue(gap() > before)
        token.performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(480)
        assertEquals(before, gap())
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    fun removingMotionClosesAnActiveGestureOrAnInterruptedTap() {
        val motion = mutableStateOf(true)
        composeRule.setContent { PactTheme { AboutToken(motion = motion.value) } }
        val token = composeRule.onNodeWithContentDescription("Split Pact seal")
        composeRule.mainClock.autoAdvance = false
        fun expectClosed() {
            composeRule.runOnIdle {
                motion.value = false
                Snapshot.sendApplyNotifications()
            }
            composeRule.mainClock.advanceTimeBy(64)
            assertEquals(
                "Aligned",
                token.fetchSemanticsNode().config[SemanticsProperties.StateDescription],
            )
        }
        token.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.mainClock.advanceTimeBy(144)
        expectClosed()
        composeRule.runOnIdle {
            motion.value = true
            Snapshot.sendApplyNotifications()
        }
        composeRule.mainClock.advanceTimeBy(64)
        token.performTouchInput {
            down(center)
            moveTo(center + Offset(52f, 0f))
        }
        composeRule.mainClock.advanceTimeBy(32)
        expectClosed()
        token.performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(384)
        assertEquals(
            "Aligned",
            token.fetchSemanticsNode().config[SemanticsProperties.StateDescription],
        )
        composeRule.mainClock.autoAdvance = true
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h800dp")
    fun theTokenHasAnAccessibleAlternativeToDraggingWithMotionDisabled() {
        composeRule.setContent { PactTheme { AboutToken(motion = false) } }
        val token = composeRule.onNodeWithContentDescription("Разделённая печать Pact")
        token.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithText("По срезу и печати", substring = true).assertIsDisplayed()
        token.captureRoboImage("src/test/screenshots/about_seal_open.png")
        composeRule.onRoot().assertAccessible()
        assertEquals(
            "Половинки раздвинуты",
            token.fetchSemanticsNode().config[SemanticsProperties.StateDescription],
        )
        token.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(
            "Половинки совмещены",
            token.fetchSemanticsNode().config[SemanticsProperties.StateDescription],
        )
    }
}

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

    private fun captureLoadedScreen(variant: String) {
        val token = composeRule.onNodeWithContentDescription("Split Pact seal")
        token.assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            val pixels = token.captureToImage().toPixelMap()
            val middle = pixels.height / 2
            val background = pixels[0, middle]
            (1 until pixels.width).any { pixels[it, middle] != background }
        }
        composeRule.onRoot().assertAccessible()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/about_loaded_$variant.png")
    }

    @Test
    fun theLightScreenAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { LoadedContent(darkTheme = false) }

        captureLoadedScreen("light")
    }

    @Test
    fun theDarkScreenAgreesWithItsRecordedScreenshot() {
        composeRule.setContent { LoadedContent(darkTheme = true) }

        captureLoadedScreen("dark")
    }

    @Test
    fun theScreenWithLargeTextAgreesWithItsRecordedScreenshot() {
        val fontScale = mutableStateOf(1f)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides
                    Density(density = density.density, fontScale = fontScale.value),
            ) {
                LoadedContent(darkTheme = false)
            }
        }

        composeRule.runOnIdle { fontScale.value = LARGE_FONT_SCALE }
        captureLoadedScreen("large_text")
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
        composeRule.onRoot().assertAccessible()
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
        composeRule.onRoot().assertAccessible()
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
        composeRule.onRoot().assertAccessible()
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
        composeRule.runOnIdle {
            state.value = ProfileUiState.Failed(PactErrorCategory.STORAGE_FAILURE)
        }
        composeRule.onRoot().assertAccessible()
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
        composeRule.onRoot().assertAccessible()
        composeRule.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    private fun showResizableProfiles(width: State<Dp>) {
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
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun theScreenInAnExpandedWindowAgreesWithItsRecordedScreenshot() {
        val width = mutableStateOf(840.dp)
        showResizableProfiles(width)
        composeRule.onNodeWithText("About Pact").assertIsDisplayed()
        composeRule.onNodeWithText("Implemented candidate").assertIsDisplayed()
        captureLoadedScreen("expanded")
        composeRule.onNodeWithContentDescription("Back to profiles").performClick()
        composeRule.onNodeWithText("Select a profile").assertIsDisplayed()
        composeRule.onRoot().assertAccessible()
        composeRule.onNodeWithText("Pact-Vault-1").performClick()
        composeRule.onNodeWithText("Implemented candidate").assertIsDisplayed()
        for (available in listOf(719, 720, 721)) {
            composeRule.runOnIdle { width.value = available.dp }
            val list = composeRule.onNodeWithText("About Pact")
            if (available < 720) list.assertDoesNotExist() else list.assertIsDisplayed()
            composeRule.onNodeWithText("Implemented candidate").assertIsDisplayed()
        }
        composeRule.runOnIdle { width.value = 320.dp }
        composeRule.onNodeWithText("About Pact").assertDoesNotExist()
        composeRule.onNodeWithText("Pact-Vault-1").assertIsDisplayed()
        composeRule.onRoot().assertAccessible()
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
        composeRule.onRoot().assertAccessible()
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
