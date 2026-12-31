// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val RECEIVE = "Receive a request or an answer"
private const val PASTE = "Paste from a message"
private const val OPEN = "Open a .pact file"
private const val SCAN = "Scan the request QR code"
private const val SHARED = "Open shared data"
private const val NOTICES = "Enable request notifications"

/** The Requests destination: who the contact is, then what the user can send and receive. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1500dp-xxhdpi")
class ContactRequestsTest : ContactScreenHarness() {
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
}
