// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ROW = 16
private const val RESTORE_KEY = "Restore data and create new identity"
private const val THIRD = 3
private const val LAST = 4
private const val GROUP = 4
private const val KEY_SIZE = 64
private const val ARABIC_THREE = '\u0663'
private const val FULLWIDTH_ZERO = '\uFF10'
internal val KEY_ROWS = TEST_KEY.chunked(ROW)

/** The entry of the recovery key in the rows of the written key. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1000dp-xxhdpi")
class RecoveryKeyEntryTest {
    @get:Rule val compose = createComposeRule()

    private val name = DeviceNameDraft(PairingSession("Pixel"))
    private var accepted: String? = null

    private fun show() = compose.setContent {
        Themed { RestoreScreen(name, {}) { accepted = it } }
    }

    private fun row(number: Int) = compose.onNode(hasSetTextAction() and hasText("Row $number"))

    private val restore
        get() = compose.onNode(hasClickAction() and hasText(RESTORE_KEY))

    private fun enter(vararg rows: String) = rows.forEachIndexed { index, text ->
        row(index + 1).performTextReplacement(text)
    }

    @Test
    fun aPastedKeyFillsAllRows() {
        show()
        for (text in listOf(TEST_KEY, " " + TEST_KEY.chunked(GROUP).joinToString("\n") + "\r\n")) {
            for (number in 1..KEY_ROWS.size) {
                enter("", "", "", "")
                row(1).performTextInput("0a")
                row(number).performTextInput(text)
                restore.performClick()
                assertEquals(TEST_KEY, accepted)
                accepted = null
            }
        }
    }

    @Test
    fun aLongPartContinuesOnlyInEmptyRows() {
        show()
        row(1).performTextInput(KEY_ROWS[0] + "b1")
        compose.onNodeWithText("18 of 64 characters.", substring = true).assertIsDisplayed()
        row(2).assertIsFocused().performTextInput(KEY_ROWS[1].drop(2))
        row(1).performTextInput("7")
        compose.onNodeWithText("Row 1 is too long. Each row has 16 characters.").assertIsDisplayed()
        compose.onNodeWithText("33 of 64 characters.", substring = true).assertIsDisplayed()
    }

    @Test
    fun aFullRowMovesTheFocusToTheNextIncompleteRow() {
        show()
        row(2).performTextInput(KEY_ROWS[1])
        row(THIRD).assertIsFocused()
        row(1).performTextInput(KEY_ROWS[0].dropLast(1))
        row(1).assertIsFocused().performTextInput("g")
        row(1).assertIsFocused().performTextReplacement(KEY_ROWS[0])
        row(THIRD).assertIsFocused().performTextInput(KEY_ROWS[2])
        row(LAST).assertIsFocused().performTextInput(KEY_ROWS.last())
        row(LAST).assertIsFocused()
        assertNull("Only the button restores", accepted)
        restore.performClick()
        assertEquals(TEST_KEY, accepted)
    }

    @Test
    fun anErrorHasItsRowAndPosition() {
        show()
        for (character in listOf('G', 'A', 'ы', ARABIC_THREE, FULLWIDTH_ZERO, '-')) {
            enter(KEY_ROWS[0], KEY_ROWS[1], "6e0d 9" + character + "4f3b85a12", KEY_ROWS.last())
            compose
                .onNodeWithText("Row 3, character 6 is not valid.", substring = true)
                .assertIsDisplayed()
            compose.onNodeWithText("Row 1, character", substring = true).assertDoesNotExist()
            restore.assertIsNotEnabled()
        }
        row(THIRD).performTextReplacement(KEY_ROWS[2])
        restore.assertIsEnabled()
    }

    @Test
    fun aKeyOfAnotherLengthIsRefused() {
        show()
        row(1).performTextInput(TEST_KEY.dropLast(1))
        restore.assertIsNotEnabled()
        enter(TEST_KEY)
        restore.assertIsEnabled()
        enter(TEST_KEY + "f")
        compose
            .onNodeWithText("The key is too long. Enter exactly $KEY_SIZE characters.")
            .assertIsDisplayed()
        restore.assertIsNotEnabled()
    }

    @Test
    fun aRestoreNeedsANameForThisPhone() {
        name.edit(" ")
        show()
        row(1).performTextInput(TEST_KEY)
        restore.performClick()
        compose.onNodeWithText("Enter a name.").assertExists()
        assertNull(accepted)
    }

    @Test
    fun aCorrectionInAFullRowKeepsTheFocus() {
        show()
        row(1).performTextInput(KEY_ROWS[0])
        row(2).assertIsFocused()
        row(1).performClick().assertIsFocused()
        row(1).performTextInputSelection(TextRange(GROUP))
        row(1).assertIsFocused().performTextInput(" ")
        row(1).assertIsFocused()
    }

    @Test
    fun aLongInvalidPartStaysInItsRow() {
        show()
        row(1).performTextInput("g" + KEY_ROWS[0])
        compose.onNodeWithText("Row 1, character 1 is not valid.", substring = true).assertExists()
        compose
            .onAllNodesWithContentDescription("0 of 16 characters", useUnmergedTree = true)
            .assertCountEquals(KEY_ROWS.size - 1)
    }
}
