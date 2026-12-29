// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ROWS = 4
private const val ROW_CHARACTERS = 16

/** The rows of the recovery key and the appearance of its screen. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1000dp-xxhdpi")
class RecoveryKeyScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr, dark: Boolean = false) =
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Themed(dark) { RecoveryKeyScreen(TEST_KEY, {}) }
            }
        }

    @Test
    fun aTapMarksOneRow() {
        show()
        val rows = compose.onAllNodes(isToggleable())
        rows.assertCountEquals(ROWS)
        rows[1].performSemanticsAction(SemanticsActions.OnClick).assertIsOn()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key.png")
        rows[2].performClick().assertIsOn()
        rows[1].assertIsOff()
        rows[2].performClick().assertIsOff()
        rows[0].assert(hasText("Row 1") and hasText(TEST_KEY.take(ROW_CHARACTERS)))
    }

    @Test
    fun theKeyInTheDarkTheme() {
        show(dark = true)
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_dark.png")
    }

    @Test
    @Config(qualifiers = "ar-w390dp-h1000dp-xxhdpi")
    fun theKeyFromRightToLeft() {
        show(LayoutDirection.Rtl)
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_rtl.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h2000dp-xxhdpi", fontScale = 2f)
    fun theKeyWithLargeRussianText() {
        show()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_ru_large.png")
    }
}
