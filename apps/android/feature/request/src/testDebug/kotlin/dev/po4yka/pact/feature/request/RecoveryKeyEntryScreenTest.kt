// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The appearance of the four rows of the recovery key. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1000dp-xxhdpi")
class RecoveryKeyEntryScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr, dark: Boolean = false) =
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Themed(dark) { RestoreScreen(DeviceNameDraft(PairingSession("Pixel")), {}) {} }
            }
        }

    /** The name of the phone is the first field. */
    private fun row(number: Int) = compose.onAllNodes(hasSetTextAction())[number]

    @Test
    fun theRowsWithAnError() {
        show()
        compose.onRoot().assertAccessible(exemptDisabledText = true)
        row(1).performTextInput(KEY_ROWS[0])
        row(2).performTextInput(KEY_ROWS[1] + "6e0d9g")
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_entry.png")
    }

    @Test
    fun theRowsInTheDarkTheme() {
        show(dark = true)
        row(1).performTextInput(TEST_KEY)
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_entry_dark.png")
    }

    @Test
    @Config(qualifiers = "ar-w390dp-h1000dp-xxhdpi")
    fun theRowsFromRightToLeft() {
        show(LayoutDirection.Rtl)
        row(1).performTextInput("9c41e07g")
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_entry_rtl.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h2000dp-xxhdpi", fontScale = 2f)
    fun theRowsWithLargeRussianText() {
        show()
        row(1).performTextInput("9c41e07g")
        compose.onRoot().assertAccessible(exemptDisabledText = true)
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_entry_ru_large.png")
    }
}
