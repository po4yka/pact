// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.ResumedContact
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.Instant
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val CHECK = "Send a contact check"
private const val OTHER = "Other requests"
private const val LATER = "Send a 24-hour contact check"
private const val PAYMENT = "Payment request"
private const val APPROVAL = "Ask for approval"
private const val DETAILS = "Ask to confirm a number or account"
private const val OPINION = "Ask for a payment opinion"
private const val RECEIVE = "Receive a request or an answer"
private const val PASTE = "Paste from a message"
private const val OPEN = "Open a .pact file"
private const val SCAN = "Scan the request QR code"
private const val SHARED = "Open shared data"
private const val NOTICES = "Enable request notifications"

private fun testContact(
    access: ContactAccess,
    rotationPending: Boolean = false,
    requestKinds: Set<RequestKind> = emptySet(),
) =
    SavedContact(
        byteArrayOf(1),
        "Nino Beridze Pixel",
        "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186",
        introduced = false,
        access = access,
        rotationPending = rotationPending,
        requestKinds = requestKinds,
    )

/** The Requests destination: who the contact is, then what the user can send and receive. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1500dp-xxhdpi")
class ContactRequestsTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private val directory = Directory()
    private var contact = testContact(ContactAccess.Ordinary)
    private var review: PreparedRequest? = null
    private var input by mutableStateOf<IncomingTransfer?>(null)
    private var opened = 0
    private val engine =
        object : PersistentRequests by directory {
            override suspend fun contacts() = persistentListOf(contact)

            override suspend fun select(contact: SavedContact): ResumedContact {
                directory.select(contact)
                return ResumedContact(contact, null, review, null)
            }
        }
    private lateinit var model: InboxModel

    private fun show(select: Boolean = true, dark: Boolean = false) {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            Themed(dark) {
                RequestsHost(
                    model,
                    qrMatrix = ::fakeQrMatrix,
                    scanner = PLACEHOLDER_SCANNER,
                    transfers = transferSlots(model, input, { input = null }, platform, HAPTICS),
                    openContacts = { opened++ },
                )
            }
        }
        compose.runOnIdle { model.unlock() }
        if (select) compose.runOnIdle { model.select(contact) }
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/$name.png")
    }

    @Test
    fun theContactIsAboveItsActions() {
        show()
        compose.assertOrder(contact.name, "Verified in person", CHECK, OTHER, LATER, PAYMENT)
        compose.assertOrder(PAYMENT, APPROVAL, RECEIVE, PASTE, OPEN, NOTICES)
        val open = compose.onNodeWithText(OPEN).getUnclippedBoundsInRoot()
        val scan = compose.onNodeWithText(SCAN).getUnclippedBoundsInRoot()
        assertEquals(open.top, scan.top)
        assertTrue(open.right < scan.left)
        capture("contact_requests")
    }

    /** Contacts has these rows, thus the destination of one contact does not repeat them. */
    @Test
    fun theDirectoryStaysInContacts() {
        show()
        compose.onAllNodesWithText(PASTE).assertCountEquals(1)
        for (row in listOf("Pair with a contact", "Prepare a revocation code")) {
            compose.onNodeWithText(row).assertDoesNotExist()
        }
        compose.onNodeWithText("Request history", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Continue exchange").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1500dp-xxhdpi")
    fun theRussianContactInTheDarkTheme() {
        show(dark = true)
        capture("contact_requests_ru_dark")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h3200dp-xhdpi", fontScale = 2f)
    fun largeTextGetsRowsInPlaceOfTiles() {
        show()
        val open = compose.onNodeWithText("Открыть файл .pact").getUnclippedBoundsInRoot()
        val scan = compose.onNodeWithText("Сканировать QR-код запроса").getUnclippedBoundsInRoot()
        assertTrue(open.bottom <= scan.top)
        capture("contact_requests_ru_large")
    }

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

    @Test
    fun anOpenRequestHidesTheNewOnes() {
        review = request()
        show()
        compose.assertOrder(contact.name, "Waiting for your answer", RECEIVE, OPEN)
        for (row in listOf(CHECK, OTHER, PASTE, SCAN)) {
            compose.onNodeWithText(row).assertDoesNotExist()
        }
    }

    @Test
    fun withoutASelectedContactTheScreenLeadsToContacts() {
        show(select = false)
        compose.onNodeWithText("Select a paired device", substring = true).assertIsDisplayed()
        compose.onNodeWithText(CHECK).assertDoesNotExist()
        compose.onNodeWithText(SCAN).assertDoesNotExist()
        compose.onAllNodesWithText(PASTE).assertCountEquals(1)
        capture("contact_requests_none")
        compose.onNodeWithText("Open Contacts").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test
    fun aSharedItemIsAboveTheContact() {
        input = IncomingTransfer(Uri.parse("content://files/1"), null)
        show()
        compose.assertOrder(SHARED, contact.name)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(SHARED).assertDoesNotExist()
        assertEquals(null, input)
    }

    /** The dialog of an exchange is a part of the tools, thus the list must keep them. */
    @Test
    @Config(qualifiers = "w390dp-h480dp-xxhdpi")
    fun theToolsStayWhenTheListLeavesThem() {
        show()
        val list = compose.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText(OPEN))
        compose.onNodeWithText(OPEN).assertIsDisplayed()
        list.performScrollToNode(hasText(contact.name))
        compose.onNodeWithText(OTHER).assertDoesNotExist()
        compose.onNodeWithText(OPEN).assertExists()
    }

    private companion object {
        val HAPTICS = TransferHaptics(true) {}
    }
}
