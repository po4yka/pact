// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.Manifest
import android.view.WindowManager
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultContact
import dev.po4yka.pact.core.ffi.VaultRecord
import dev.po4yka.pact.core.ffi.VaultStatus
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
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

    @Test
    fun theJournalOpensInItsOwnListOnACompactScreen() {
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultSettings(
                    VaultStatus(1uL, "Home", 1uL, null),
                    null,
                    null,
                    VaultActions({}, {}, {}, {}),
                )
            }
        }
        compose.onNodeWithText("Local journal").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Prepare local journal").assertIsDisplayed()
    }

    @Test
    fun aLongJournalComposesOnlyTheVisibleRowsAndKeepsAnExpandedRow() {
        val record =
            VaultRecord::class
                .java
                .declaredConstructors
                .first { it.parameterCount == 5 }
                .apply { isAccessible = true }
                .newInstance(
                    true,
                    0L,
                    VaultRecord.Phase.Approved,
                    VaultRecord.NextAction.None,
                    false,
                ) as VaultRecord
        val contact =
            VaultContact::class
                .java
                .declaredConstructors
                .first { it.parameterCount == 4 }
                .newInstance(
                    "Dana",
                    VaultContact.Access.Active,
                    List(512) { record }.toImmutableList(),
                    persistentListOf(VaultContact.Access.Active),
                ) as VaultContact
        compose.setContent {
            val expanded = remember { mutableStateSetOf<Int>() }
            PactTheme(darkTheme = false) { LazyColumn { contactDetail(contact, expanded) } }
        }
        val list = compose.onNode(hasScrollToIndexAction())
        val rows = compose.onAllNodes(hasClickAction())
        assertTrue(rows.fetchSemanticsNodes().size < 50)
        rows[0].performClick()
        compose.onNodeWithText("Incoming request").assertIsDisplayed()
        list.performScrollToIndex(500)
        compose.onNodeWithText("Incoming request").assertDoesNotExist()
        list.performScrollToIndex(0)
        compose.onNodeWithText("Incoming request").assertIsDisplayed()
    }
}
