// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import android.Manifest
import android.view.WindowManager
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultCapacity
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

    private fun longJournal(): VaultStatus {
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
        val constructor = VaultCapacity::class.java.declaredConstructors.single()
        val capacity =
            constructor.parameterTypes
                .single()
                .declaredConstructors
                .first { it.parameterCount == 9 }
                .apply { isAccessible = true }
                .newInstance(512, 1024, 0, 2048, 8192, 0, 0, 30, false)
        return VaultStatus(
            1uL,
            "Home",
            1uL,
            null,
            persistentListOf(contact),
            constructor.newInstance(capacity) as VaultCapacity,
        )
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun aLongJournalComposesOnlyTheVisibleRowsAndKeepsAnExpandedRow() {
        val width = mutableStateOf(390.dp)
        val status = longJournal()
        compose.setContent {
            PactTheme(darkTheme = false) {
                VaultSettings(
                    status,
                    null,
                    null,
                    VaultActions({}, {}, {}, {}),
                    Modifier.width(width.value),
                )
            }
        }
        compose.onNodeWithText("Local journal").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Dana", substring = true).performScrollTo().performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        val rows = compose.onAllNodes(hasClickAction())
        assertTrue(rows.fetchSemanticsNodes().size < 50)
        compose.onNodeWithText("1. Approved").performScrollTo().performClick()
        compose.onNodeWithText("Incoming request").assertIsDisplayed()
        width.value = 840.dp
        compose.onNodeWithText("Incoming request").assertIsDisplayed()
        list.performScrollToIndex(500)
        width.value = 390.dp
        compose.onNodeWithText("Incoming request").assertDoesNotExist()
        list.performScrollToIndex(0)
        compose.onNodeWithText("Incoming request").assertIsDisplayed()
    }
}
