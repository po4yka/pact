// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h900dp")
class JournalSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun preparationRequiresConfirmationAndAChangedSnapshotCancelsIt() {
        val status = mutableStateOf(VaultStatus(1uL, "Home", 1uL, null))
        var calls = 0
        val actions = VaultActions({}, {}, {}, {}, prepare = { calls++ })
        compose.setContent {
            PactTheme(darkTheme = false) { JournalSettings(status.value, null, null, actions) }
        }
        val start = compose.onNodeWithText("Prepare local journal")
        val confirm = compose.onNodeWithText("Upgrade to format 3")
        start.performClick()
        compose
            .onNodeWithText("This upgrade cannot be undone.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        start.performClick()
        compose.runOnIdle { status.value = VaultStatus(2uL, "Home", 1uL, null) }
        confirm.assertDoesNotExist()
        assertEquals(0, calls)
        start.performClick()
        confirm.performClick()
        assertEquals(1, calls)
    }
}
