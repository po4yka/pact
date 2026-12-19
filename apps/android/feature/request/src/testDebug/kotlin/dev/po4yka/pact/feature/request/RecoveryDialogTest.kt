// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RecoveryDialogTest {
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createComposeRule()

    @Test
    fun restoreNeedsACompleteKeyAndExplicitConfirmation() {
        val text = "0123456789abcdef".repeat(4)
        var accepted: String? = null
        compose.setContent { Themed { RecoveryKeyDialog({}) { accepted = it } } }
        val confirm = compose.onNode(hasClickAction() and hasText("Restore archive"))
        val entry = compose.onNode(hasSetTextAction())
        confirm.assertIsNotEnabled()
        entry.performTextInput(text.dropLast(1))
        confirm.assertIsNotEnabled()
        entry.performTextInput(text.takeLast(1))
        confirm.assertIsEnabled()
        assertNull(accepted)
        confirm.performClick()
        assertEquals(text, accepted)
    }
}
