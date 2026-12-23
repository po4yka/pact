// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.HistoricalContact
import dev.po4yka.pact.core.ffi.RecoveredData
import dev.po4yka.pact.core.ffi.ReplacementPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val RECOVERY_KEY_LENGTH = 64
private const val HEX_DIGITS = "0123456789abcdef"
private val RECOVERY_KEY = HEX_DIGITS.repeat(RECOVERY_KEY_LENGTH / HEX_DIGITS.length)

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RecoveryDialogTest {
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createComposeRule()

    private val name = DeviceNameDraft(PairingSession("a"))

    @Test
    fun olderArchivesOfferPairingWithoutClaimingTheyCanCheckTheLostPhone() {
        val records = RecoveredData(emptyList(), emptyList(), false)
        var pairing = false
        compose.setContent {
            Themed {
                LazyColumn {
                    replacementSteps(
                        RecoveryGuide(records, null),
                        { error("No card") },
                        { pairing = true },
                    )
                }
            }
        }
        compose
            .onNodeWithText("Pair again in person with each contact.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Check the old revocation file").assertDoesNotExist()
        compose.onNodeWithText("Pair with a contact").performClick()
        assertEquals(true, pairing)
    }

    @Test
    fun aReplacementOnlySuggestsContactsWhoStillNeedPairing() {
        val records =
            RecoveredData(
                listOf(
                    HistoricalContact("A", "Already paired", false),
                    HistoricalContact("B", "Needs pairing", false),
                    HistoricalContact("C", "Blocked", true),
                ),
                emptyList(),
                null,
            )
        val plan = ReplacementPlan("Old ID", "First phone", "New ID", listOf("B"))
        var opened = false
        compose.setContent {
            Themed {
                LazyColumn {
                    replacementSteps(RecoveryGuide(records, plan), { opened = true }, {})
                }
            }
        }
        compose.onNodeWithText("Old ID").assertIsDisplayed()
        compose.onNodeWithText("New ID").assertIsDisplayed()
        compose.onNodeWithText("Needs pairing").assertIsDisplayed()
        compose.onNodeWithText("Already paired").assertDoesNotExist()
        compose.onNodeWithText("Blocked").assertDoesNotExist()
        compose.onNodeWithText("Check the old revocation file").performClick()
        assertEquals(true, opened)
    }

    @Test
    fun invalidKeyNeverSubmitsThePreviousSecret() {
        compose.setContent {
            Themed { RecoveryKeyDialog(name, {}) { error("Unexpected restore") } }
        }
        val entry = compose.onNode(hasSetTextAction() and hasText("Recovery key"))
        val confirm = compose.onNode(hasClickAction() and hasText("Restore archive"))
        entry.performTextReplacement("a".repeat(RECOVERY_KEY_LENGTH))
        confirm.assertIsEnabled()
        entry.performTextReplacement("b".repeat(RECOVERY_KEY_LENGTH + 1))
        compose.onNodeWithText("The key is too long.", substring = true).assertIsDisplayed()
        confirm.assertIsNotEnabled()
        listOf("A", "ы").forEach {
            entry.performTextReplacement("0".repeat(RECOVERY_KEY_LENGTH - 1) + it)
            compose.onNodeWithText("Use only digits", substring = true).assertIsDisplayed()
            confirm.assertIsNotEnabled()
        }
    }

    @Test
    fun restoreNeedsACompleteKeyAndExplicitConfirmation() {
        var accepted: String? = null
        compose.setContent { Themed { RecoveryKeyDialog(name, {}) { accepted = it } } }
        val confirm = compose.onNode(hasClickAction() and hasText("Restore archive"))
        val entry = compose.onNode(hasSetTextAction() and hasText("Recovery key"))
        confirm.assertIsNotEnabled()
        entry.performTextInput(RECOVERY_KEY.dropLast(1))
        confirm.assertIsNotEnabled()
        entry.performTextInput(RECOVERY_KEY.takeLast(1))
        confirm.assertIsEnabled()
        assertNull(accepted)
        confirm.performClick()
        assertEquals(RECOVERY_KEY, accepted)
    }

    @Test
    fun aKeyCopiedInGroupsRestoresTheArchive() {
        var accepted: String? = null
        compose.setContent { Themed { RecoveryKeyDialog(name, {}) { accepted = it } } }
        compose
            .onNode(hasSetTextAction() and hasText("Recovery key"))
            .performTextInput(RECOVERY_KEY.chunked(HEX_DIGITS.length / 2).joinToString(" ") + "\n")
        compose.onNode(hasClickAction() and hasText("Restore archive")).performClick()
        assertEquals(RECOVERY_KEY, accepted)
    }

    @Test
    fun aRestoreNeedsANameForThisPhone() {
        name.edit(" ")
        compose.setContent { Themed { RecoveryKeyDialog(name, {}) { error("Unexpected") } } }
        compose
            .onNode(hasSetTextAction() and hasText("Recovery key"))
            .performTextInput(RECOVERY_KEY)
        compose.onNode(hasClickAction() and hasText("Restore archive")).performClick()
        compose.onNodeWithText("Enter a name.").assertExists()
    }
}
