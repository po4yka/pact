// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.view.WindowManager
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.designsystem.R as DesignR
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private const val ID = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"
private const val CODE = "2abb36f176f54a939dff487d7f9d6ac152d0a354a0cad8848b696dce99ee1186"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class FingerprintSheetTest {
    @get:Rule(order = 0) val hideOverlayWindows = GrantHideOverlayWindowsRule()

    @get:Rule(order = 1) val compose = createComposeRule()

    private var shown by mutableStateOf(true)
    private var selections = 0
    private var menu: TextContextMenuDataProvider? = null
    private val menus =
        object : TextContextMenuProvider {
            override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                menu = dataProvider
                awaitCancellation()
            }
        }

    @Test
    fun theWindowOfTheSheetIsProtected() {
        open()
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        assertTrue(window.decorView.isAccessibilityDataSensitive)
        assertTrue(window.decorView.filterTouchesWhenObscured)
        val manager = window.context.getSystemService(TextClassificationManager::class.java)
        assertSame(TextClassifier.NO_OP, manager.textClassifier)
    }

    @Test
    fun theSheetIdentifiesTheContactAndItsButtonDoesNotSelectIt() {
        open()
        for (text in listOf("Local name — Work phone", "Phone")) {
            compose
                .onNode(hasText(text) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
                .assertExists()
        }
        assertEquals(0, selections)
    }

    @Test
    fun theSheetClosesWhenTheContactGoesAway() {
        open()
        shown = false
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun onlyOneRowHasTheMarkAndASecondTapRemovesIt() {
        open()
        val first = compose.onNodeWithContentDescription("Mark row 1")
        val second = compose.onNodeWithContentDescription("Mark row 2")
        first.performClick().assertIsOn()
        second.performClick().assertIsOn()
        first.assertIsOff()
        second.performClick().assertIsOff()
    }

    @Test
    fun eachRowAndTheFullCodeHaveACopyAction() {
        open()
        for (row in 1..4) {
            compose.onNodeWithContentDescription("Copy row $row").performClick()
            assertClip(CODE.chunked(16)[row - 1])
        }
        compose.onNodeWithText("Copy all 64 characters").performScrollTo().performClick()
        assertClip(CODE)
    }

    @Test
    fun theConfirmationNamesTheRowAndGoesAway() {
        open()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Copy row 2").performClick()
        compose.mainClock.advanceTimeBy(100)
        val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        compose.onNode(hasText("Row 2 copied.") and live).assertExists()
        compose.mainClock.advanceTimeBy(2_100)
        compose.onNodeWithText("Row 2 copied.").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theKeyboardCopyOfASelectionIsSensitiveAndHasNoSpaces() {
        open()
        selectFirstRow()
        compose.onNode(row(1), useUnmergedTree = true).performKeyInput {
            withKeyDown(Key.CtrlLeft) { pressKey(Key.C) }
        }
        assertClip(CODE.take(16))
    }

    @Test
    fun theMenuOfASelectionHasNoActionOfAnotherApplication() {
        val other =
            ActivityInfo().apply {
                packageName = "com.example.other"
                name = "com.example.other.Translate"
                exported = true
            }
        val filter =
            IntentFilter(Intent.ACTION_PROCESS_TEXT).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataType("text/plain")
            }
        shadowOf(ApplicationProvider.getApplicationContext<Context>().packageManager).run {
            addOrUpdateActivity(other)
            addIntentFilterForActivity(ComponentName(other.packageName, other.name), filter)
        }
        open()
        selectFirstRow()
        val items = compose.runOnIdle { checkNotNull(menu).data().components }
        assertEquals(listOf(TextContextMenuKeys.CopyKey), items.map { it.key })
        compose.runOnIdle {
            (items.single() as TextContextMenuItem).onClick(
                object : TextContextMenuSession {
                    override fun close() = Unit
                },
            )
        }
        assertClip(CODE.take(16))
    }

    @Test fun theSheetInTheLightTheme() = capture("fingerprint_sheet")

    @Test fun theSheetInTheDarkTheme() = capture("fingerprint_sheet_dark", dark = true)

    @Test
    @Config(qualifiers = "w320dp-h1400dp-xxhdpi", fontScale = 2f)
    fun theSheetAtLargeTextOnANarrowScreen() = capture("fingerprint_sheet_large")

    @Test
    @Config(qualifiers = "iw-ldrtl-w390dp-h844dp-xxhdpi")
    fun theSheetKeepsTheOrderOfTheCodeInARightToLeftLayout() =
        capture("fingerprint_sheet_rtl", direction = LayoutDirection.Rtl)

    /** A long press at the start of the row and a drag to its end. */
    private fun selectFirstRow() {
        compose.onNode(row(1), useUnmergedTree = true).performTouchInput {
            down(Offset(1f, centerY))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(center)
            moveTo(Offset(right - 1f, centerY))
            up()
        }
        compose.waitForIdle()
    }

    private fun row(number: Int) =
        hasText(CODE.chunked(16)[number - 1]) and hasAnyAncestor(isDialog())

    private fun assertClip(expected: String) {
        compose.waitForIdle()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clip = checkNotNull(context.getSystemService(ClipboardManager::class.java).primaryClip)
        assertEquals(expected, clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
    }

    private fun capture(
        name: String,
        dark: Boolean = false,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        val info = ApplicationProvider.getApplicationContext<Context>().applicationInfo
        info.flags = info.flags or ApplicationInfo.FLAG_SUPPORTS_RTL
        open(dark, direction, touch = false)
        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState))[1]
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(isDialog()).assertAccessible()
        compose.onNode(isDialog()).captureRoboImage("src/test/screenshots/$name.png")
    }

    /** An image test opens the sheet without a touch, because a ripple changes the image. */
    private fun open(
        dark: Boolean = false,
        direction: LayoutDirection = LayoutDirection.Ltr,
        touch: Boolean = true,
    ) {
        val contact = SavedContact(byteArrayOf(1), "Phone", ID, localAlias = "Work phone")
        compose.setContent {
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalTextContextMenuToolbarProvider provides menus,
            ) {
                Themed(dark) {
                    if (shown) ContactChoice(contact, false, opensRequests = true) { selections++ }
                }
            }
        }
        val action =
            ApplicationProvider.getApplicationContext<Context>()
                .getString(DesignR.string.fingerprint_show_large)
        val button = compose.onNodeWithContentDescription("$action · ${contact.label}")
        if (touch) button.performClick()
        else button.performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
}
