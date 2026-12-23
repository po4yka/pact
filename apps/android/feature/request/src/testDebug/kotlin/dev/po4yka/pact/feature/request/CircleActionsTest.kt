// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.CircleMember
import dev.po4yka.pact.core.ffi.CircleReport
import dev.po4yka.pact.core.ffi.CircleStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class CircleActionsTest {
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createComposeRule()

    private val peer = phone(1)
    private val revoked = phone(2, status = CircleStatus.Revoked)

    private fun phone(
        id: Int,
        member: Boolean = true,
        status: CircleStatus = CircleStatus.Paired,
    ) = CircleMember(byteArrayOf(id.toByte()), "Phone", "ID-$id", member, status, false)

    @Test
    fun requireTwoDifferentMembersAndAnActiveRecipient() {
        assertFalse(phone(1).canReportTo(peer))
        assertFalse(peer.canReportTo(revoked))
        assertFalse(peer.canReportTo(phone(2, member = false)))
        assertFalse(phone(2, member = false).canReportTo(peer))
        assertTrue(revoked.canReportTo(peer))
        assertTrue(phone(2, status = CircleStatus.LocalBlock).canReportTo(peer))
    }

    @Test
    fun addingAPhoneRequiresAnExplicitConfirmation() {
        val outside = phone(3, member = false)
        var changed = false
        compose.setContent {
            Themed {
                Column { MembershipRow(outside, { error("Outside circle") }) { changed = true } }
            }
        }
        compose.onNodeWithText("Exchange updates with the selected phone").assertDoesNotExist()
        compose.onNodeWithText("Add to circle").performClick()
        assertFalse(changed)
        compose.onNode(hasText("ID-3") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(hasText("Add to circle") and hasAnyAncestor(isDialog())).performClick()
        assertTrue(changed)
    }

    @Test
    fun blockedPhonesCannotJoinOrActAsPeers() {
        val outside = phone(3, member = false, status = CircleStatus.LocalBlock)
        compose.setContent {
            Themed {
                Column {
                    MembershipRow(outside, {}, {})
                    MembershipRow(revoked, {}, {})
                }
            }
        }
        compose.onNodeWithText("Exchange updates with the selected phone").assertDoesNotExist()
        compose.onNodeWithText("Add to circle").assertDoesNotExist()
        compose.onNodeWithText("Remove from circle").assertIsDisplayed()
        compose.onNodeWithText("Signed revocation available").assertIsDisplayed()
    }

    @Test
    fun anInquiryCannotApplyEvenWhenThereIsLocalEvidence() {
        var dismissed = false
        val report = CircleReport(revoked, 1234, false)
        compose.setContent {
            Themed {
                CirclePreview(peer, report, { dismissed = true }) { error("No incoming evidence") }
            }
        }
        compose.onNodeWithText("Verify and block").assertDoesNotExist()
        compose.onNodeWithText("This request proves nothing", substring = true).assertExists()
        compose.onNodeWithText("Close").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun applyingARevocationNeedsConfirmationForBothDisplayedPhones() {
        var applied = false
        val report = CircleReport(phone(2), 1234, true)
        compose.setContent {
            Themed { CirclePreview(peer, report, {}) { applied = true } }
        }
        compose.onNodeWithText("ID-1").assertExists()
        compose.onNodeWithText("ID-2").assertExists()
        compose.onNodeWithText("Time reported by the sender", substring = true).assertExists()
        assertFalse(applied)
        compose.onNodeWithText("Verify and block").performClick()
        assertTrue(applied)
    }
}
