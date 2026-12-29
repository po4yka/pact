// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.HistoricalContact
import dev.po4yka.pact.core.ffi.RecoveredData
import dev.po4yka.pact.core.ffi.ReplacementPlan
import org.junit.Assert.assertEquals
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
}
