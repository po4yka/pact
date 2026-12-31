// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.activity.ComponentDialog
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.ffi.SavedContact
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private const val ID = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"
private const val ONE_ROW =
    "2ABB36F1 76F54A93 9DFF487D 7F9B6AC1 52D0A354 A0CAD884 8B696DCE 99EE1186"
private val ALL_ROWS = "0123456789abcdef".repeat(4)

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class FingerprintComparisonTest {
    @get:Rule(order = 0) val hideOverlayWindows = GrantHideOverlayWindowsRule()

    @get:Rule(order = 1) val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clipboard = context.getSystemService(ClipboardManager::class.java)

    @Test
    fun aMatchIsAnnouncedAndNamesEachRow() {
        open()
        paste(ID)
        assertAnnounced("The codes match. This result does not change the status")
        compose.onNodeWithText("The codes match").assertExists()
        for (row in 1..4) compose.onNode(hasText("Row $row matches.")).assertExists()
    }

    @Test
    fun aDifferentRowShowsBothCodes() {
        open()
        paste(ONE_ROW)
        assertAnnounced("The codes are different. Different rows: 2.")
        for ((title, code) in
            listOf(
                "Saved for this contact" to "9dff487d7f9d6ac1",
                "In the pasted code" to "9dff487d7f9b6ac1",
            )) {
            compose.onNode(hasText(title) and hasText(code)).assertExists()
        }
    }

    @Test
    fun aTextThatIsNotAFullCodeShowsTheProblemInTheSheet() {
        open()
        paste("2abb")
        problem("This is not a full code.").assertExists()
        assertAnnounced("This is not a full code.")
        compose.onNodeWithText("Copy all 64 characters").assertExists()
    }

    @Test
    fun anEmptyClipboardShowsTheProblem() {
        open()
        clipboard.clearPrimaryClip()
        tapPaste("Compare a copied code")
        problem("This is not a full code.").assertExists()
    }

    @Test
    fun aCopyOfPactIsNotCompared() {
        open()
        click(compose.onNodeWithText("Copy all 64 characters"))
        tapPaste("Compare a copied code")
        problem("Pact copied this code on this phone.").assertExists()
        compose.onNodeWithText("The codes match").assertDoesNotExist()
        paste(ID)
        compose.onNodeWithText("The codes match", substring = true).assertExists()
    }

    @Test
    fun aWrongPasteRemovesTheEarlierResult() {
        open()
        paste(ID)
        paste("2abb", "Compare a different code")
        problem("This is not a full code.").assertExists()
        compose.onNodeWithText("The codes match").assertDoesNotExist()
        paste(ONE_ROW, "Compare a different code")
        compose.onNodeWithText("The codes are different").assertExists()
    }

    @Test
    fun backOpensTheFingerprintAgainWithItsMark() {
        open()
        val mark = compose.onNodeWithContentDescription("Mark row 2")
        click(mark)
        paste(ID)
        mark.assertDoesNotExist()
        val sheet = ShadowDialog.getLatestDialog() as ComponentDialog
        compose.runOnUiThread { sheet.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(
            ToggleableState.On,
            mark.fetchSemanticsNode().config[SemanticsProperties.ToggleableState],
        )
        compose.onNodeWithText("The codes match").assertDoesNotExist()
    }

    @Test
    fun theSheetComparesNothingBeforeATap() {
        clipboard.setPrimaryClip(ClipData.newPlainText("", ID))
        open()
        compose.onNodeWithText("The codes match").assertDoesNotExist()
    }

    @Test fun theCodesMatchInTheLightTheme() = capture("fingerprint_match", ID)

    @Test fun theCodesMatchInTheDarkTheme() = capture("fingerprint_match_dark", ID, dark = true)

    @Test fun oneRowIsDifferentInTheLightTheme() = capture("fingerprint_one_row", ONE_ROW)

    @Test
    fun oneRowIsDifferentInTheDarkTheme() =
        capture("fingerprint_one_row_dark", ONE_ROW, dark = true)

    @Test
    @Config(qualifiers = "ru-w390dp-h844dp-xxhdpi")
    fun oneRowIsDifferentInRussian() = capture("fingerprint_one_row_ru", ONE_ROW)

    @Test
    @Config(qualifiers = "w320dp-h2000dp-xxhdpi", fontScale = 2f)
    fun oneRowIsDifferentAtLargeTextOnANarrowScreen() =
        capture("fingerprint_one_row_large", ONE_ROW)

    @Test
    @Config(qualifiers = "iw-ldrtl-w390dp-h844dp-xxhdpi")
    fun theResultKeepsTheOrderOfTheCodesInARightToLeftLayout() =
        capture("fingerprint_one_row_rtl", ONE_ROW, direction = LayoutDirection.Rtl)

    @Test
    @Config(qualifiers = "w390dp-h1300dp-xxhdpi")
    fun allRowsAreDifferent() = capture("fingerprint_all_rows", ALL_ROWS)

    @Test
    @Config(qualifiers = "w390dp-h1000dp-xxhdpi")
    fun theProblemIsBelowThePasteAction() = capture("fingerprint_not_full", "2abb")

    /** TalkBack reads the title of a pane that appears. */
    private fun assertAnnounced(text: String) {
        val pane =
            SemanticsMatcher("has a pane title that starts with $text") {
                it.config.getOrNull(SemanticsProperties.PaneTitle)?.startsWith(text) == true
            }
        compose.onNode(pane).assertExists()
    }

    private fun problem(text: String) =
        compose.onNode(hasText(text, substring = true) and hasAnyAncestor(isDialog()))

    private fun paste(text: String, action: String = string(DesignR.string.fingerprint_compare)) {
        clipboard.setPrimaryClip(ClipData.newPlainText("", text))
        tapPaste(action)
    }

    private fun tapPaste(action: String) {
        click(compose.onNodeWithText(action).performScrollTo())
    }

    /** A semantics action leaves no ripple in an image. */
    private fun click(node: SemanticsNodeInteraction) {
        node.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun string(id: Int): String = context.getString(id)

    private fun capture(
        name: String,
        text: String,
        dark: Boolean = false,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        context.applicationInfo.flags =
            context.applicationInfo.flags or ApplicationInfo.FLAG_SUPPORTS_RTL
        open(dark, direction)
        paste(text)
        compose.onNode(isDialog()).assertAccessible()
        captureDialog("src/test/screenshots/$name.png")
    }

    private fun open(dark: Boolean = false, direction: LayoutDirection = LayoutDirection.Ltr) {
        val contact = SavedContact(byteArrayOf(1), "Nino Beridze Pixel", ID)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Themed(dark) { ContactCard(contact, null, {}, null) {} }
            }
        }
        val action = string(DesignR.string.fingerprint_show_large)
        click(compose.onNodeWithContentDescription("$action · ${contact.label}"))
    }
}
