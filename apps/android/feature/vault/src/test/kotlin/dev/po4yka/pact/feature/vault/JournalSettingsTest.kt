// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.Manifest
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h900dp")
class JournalSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun preparationRequiresConfirmationAndAChangedSnapshotCancelsIt() {
        shadowOf(RuntimeEnvironment.getApplication())
            .grantPermissions(Manifest.permission.HIDE_OVERLAY_WINDOWS)
        val status = mutableStateOf(VaultStatus(1uL, "Home", 1uL, null))
        var calls = 0
        val actions = VaultActions({}, {}, {}, {}, prepare = { calls++ })
        compose.setContent {
            PactTheme(darkTheme = false) { JournalSettings(status.value, null, null, actions) }
        }
        val start = compose.onNodeWithText("Prepare local journal")
        val confirm = compose.onNode(hasText("Upgrade the vault") and hasClickAction())
        start.performClick()
        compose.onNode(isDialog()).assertExists()
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        assertTrue(window.decorView.isAccessibilityDataSensitive)
        assertTrue(window.decorView.filterTouchesWhenObscured)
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
