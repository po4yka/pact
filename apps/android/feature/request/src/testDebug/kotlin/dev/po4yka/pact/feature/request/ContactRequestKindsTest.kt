// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.Instant
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The request types that each kind of contact has (ADR-053). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1500dp-xxhdpi")
class ContactRequestKindsTest : ContactScreenHarness() {
    @Test
    fun aContactForChecksOnlyHasOnlyContactChecks() {
        contact = testContact(ContactAccess.Checks)
        show()
        compose.assertOrder(CHECK, OTHER, LATER)
        for (row in listOf(PAYMENT, APPROVAL, DETAILS, OPINION)) {
            compose.onNodeWithText(row).assertDoesNotExist()
        }
    }

    /** A key change pauses the contact and keeps it selected, thus the screen reaches its guard. */
    @Test
    fun aPausedContactFromAMeetingHasNoOtherRequest() {
        contact = testContact(ContactAccess.Ordinary, rotationPending = true)
        show()
        compose.onNodeWithText(contact.name).assertIsDisplayed()
        for (row in listOf(OTHER, LATER)) compose.onNodeWithText(row).assertDoesNotExist()
    }

    @Test
    fun aContactFromAMeetingHasTheRowsOfTheNewTypes() {
        contact = testContact(ContactAccess.Ordinary, requestKinds = RequestKind.entries.toSet())
        show()
        compose.assertOrder(LATER, PAYMENT, DETAILS, OPINION, APPROVAL)
    }

    /** The types of a meeting stay closed for a remote contact, also after the wait. */
    @Test
    fun aRemoteContactGetsTheTypesThatAreOpen() {
        contact =
            remoteContact(
                setOf(
                    RequestKind.ContactCheck,
                    RequestKind.ClaimConfirmation,
                    RequestKind.DetailsConfirmation,
                    RequestKind.PaymentOpinion,
                ),
                opensAt = null,
            )
        show()
        compose.assertOrder(OTHER, LATER, PAYMENT, DETAILS, OPINION)
        compose.onNodeWithText(APPROVAL).assertDoesNotExist()
    }

    @Test
    fun aRemoteContactInItsWaitShowsWhenMoreOpens() {
        contact =
            remoteContact(setOf(RequestKind.ContactCheck), Instant.parse("2027-03-14T12:00:00Z"))
        show()
        compose.onNodeWithText(CHECK).assertIsDisplayed()
        val note = hasText("requests open on", substring = true)
        compose.onNode(note and hasText("2027", substring = true)).assertIsDisplayed()
        compose.assertOrder(CHECK, OTHER, LATER)
        for (row in listOf(PAYMENT, DETAILS, OPINION, APPROVAL)) {
            compose.onNodeWithText(row).assertDoesNotExist()
        }
    }

    @Test
    fun eachTypeFollowsItsOwnEntry() {
        contact = remoteContact(setOf(RequestKind.DetailsConfirmation), opensAt = null)
        show()
        compose.onNodeWithText(DETAILS).assertIsDisplayed()
        for (row in listOf(PAYMENT, OPINION)) compose.onNodeWithText(row).assertDoesNotExist()
    }

    @Test
    fun aPausedContactGetsNoOtherRequest() {
        contact =
            remoteContact(
                setOf(RequestKind.DetailsConfirmation),
                Instant.EPOCH,
                rotationPending = true,
            )
        show()
        compose.onNodeWithText(contact.name).assertIsDisplayed()
        for (row in listOf(OTHER, LATER, DETAILS)) compose.onNodeWithText(row).assertDoesNotExist()
        compose.onNodeWithText("requests open on", substring = true).assertDoesNotExist()
    }

    private fun remoteContact(
        kinds: Set<RequestKind>,
        opensAt: Instant?,
        rotationPending: Boolean = false,
    ) =
        SavedContact(
            byteArrayOf(1),
            "Nino Beridze Pixel",
            "2abb36f1",
            remote = "Signal",
            rotationPending = rotationPending,
            requestKinds = kinds,
            opensAt = opensAt,
        )
}
