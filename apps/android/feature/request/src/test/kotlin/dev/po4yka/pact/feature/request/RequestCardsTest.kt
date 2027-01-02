// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.RequestKind
import dev.po4yka.pact.core.ffi.SavedContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val YOURS = "Waiting for your answer"
private const val THEIRS = "Waiting for an answer"
private const val WAITING = "No answer yet. When you get it, paste it or open its file in Requests."
private const val SEND = "Send this request. Contact check for Phone"
private const val REMOVE = "Cancel request locally"
private const val CLOSE = "Close without answering"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class RequestCardsTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private var state by mutableStateOf(InboxState(hasContact = true))
    private var opened = 0
    private var sent = 0

    private fun show(shown: InboxState, direction: LayoutDirection = LayoutDirection.Ltr) {
        state = shown
        val actions = InboxActions({ opened++ }, { sent++ }, {}, {}, {})
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Themed { InboxScreen(state, "Phone", actions, cancel = { Text(REMOVE) }) }
            }
        }
    }

    /**
     * The saved inbox with a selected contact: the first has a sent request, the second a review.
     */
    private fun saved(dark: Boolean = false, contact: (Directory) -> SavedContact) {
        val directory = Directory()
        lateinit var model: InboxModel
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed(dark) { RequestsHost(model, directory = false) }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.select(contact(directory)) }
        compose.waitForIdle()
    }

    private fun confirm(action: String) {
        compose.onNodeWithText(action).performClick()
        compose
            .onNode(hasText(action) and hasAnyAncestor(isDialog()) and hasClickAction())
            .performClick()
        compose.waitForIdle()
    }

    @Test
    fun theCardOfTheIncomingRequestClosesItAfterAConfirmation() {
        saved { it.second }
        compose.onNodeWithText(YOURS).assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/request_card_incoming.png")
        compose
            .onNodeWithContentDescription("$CLOSE · Payment request from Phone · B")
            .performClick()
        compose.onNodeWithText("You cannot reply later", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(YOURS).assertIsDisplayed()
        confirm(CLOSE)
        compose.onNodeWithText(YOURS).assertDoesNotExist()
        compose.onNodeWithText("Send a contact check").assertIsDisplayed()
    }

    @Test
    fun theCardOfTheSentRequestRemovesItAfterAConfirmation() {
        saved(dark = true) { it.first }
        compose.onNodeWithText(THEIRS).assertIsDisplayed()
        compose.onNodeWithText("Request for Phone · A").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/request_card_sent_dark.png")
        confirm(REMOVE)
        compose.onNodeWithText(THEIRS).assertDoesNotExist()
        compose.onNodeWithText("Send a contact check").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-mdpi")
    fun wideInboxSeparatesASentRequestFromTheReceiveActions() {
        saved { it.first }
        val sent = compose.onNodeWithText("Request for Phone · A").assertIsDisplayed()
        val receive = compose.onNodeWithText("Receive a request or an answer").assertIsDisplayed()
        assertTrue(
            sent.fetchSemanticsNode().boundsInRoot.right <
                receive.fetchSemanticsNode().boundsInRoot.left,
        )
    }

    @Test
    fun theTitleOfASentRequestNamesItsType() {
        show(InboxState(hasContact = true, outgoing = true))
        val titles =
            mapOf(
                null to "Request for Phone",
                RequestKind.ContactCheck to "Contact check for Phone",
                RequestKind.ClaimConfirmation to "Payment request for Phone",
                RequestKind.ActionApproval to "Family action for Phone",
                RequestKind.DeviceAdmission to "Device admission proposal for Phone",
                RequestKind.DeviceRevocation to "Device revocation proposal for Phone",
                RequestKind.DetailsConfirmation to "Number or account check for Phone",
                RequestKind.PaymentOpinion to "Opinion request for Phone",
            )
        assertEquals(RequestKind.entries.size + 1, titles.size)
        for ((kind, title) in titles) {
            state = state.copy(outgoingKind = kind)
            compose.onNodeWithText(title).assertIsDisplayed()
        }
    }

    @Test
    fun anEndedRequestKeepsOnlyItsRemoval() {
        val open = SentDeadline(Freshness.Interactive, NOW.plusSeconds(60))
        show(SENT.copy(outgoingDeadline = open))
        compose.onNodeWithText(THEIRS).assertIsDisplayed()
        compose.onNodeWithText(WAITING).assertIsDisplayed()
        compose.onNodeWithContentDescription(SEND).assertIsDisplayed()
        state = SENT.copy(outgoingDeadline = open.copy(at = NOW))
        compose.onNodeWithText("Contact check for Phone").assertIsDisplayed()
        compose.onNodeWithText("The request expired").assertIsDisplayed()
        compose.onNodeWithText(THEIRS).assertDoesNotExist()
        compose.onNodeWithText(WAITING).assertDoesNotExist()
        compose.onNodeWithContentDescription(SEND).assertDoesNotExist()
        compose.onNodeWithText(REMOVE).assertIsDisplayed()
    }

    @Test
    fun aRequestThatCanOnlyReceiveHasNoSendAction() {
        show(SENT)
        compose.onNodeWithContentDescription(SEND).performClick()
        assertEquals(1, sent)
        state = SENT.copy(receiveOnly = true)
        compose.onNodeWithText(WAITING).assertIsDisplayed()
        compose.onNodeWithContentDescription(SEND).assertDoesNotExist()
    }

    @Test
    fun theReviewActionNamesItsRequest() {
        show(InboxState(hasContact = true, incoming = request()))
        compose
            .onNodeWithContentDescription("Review the request. Contact check from Phone")
            .performClick()
        assertEquals(1, opened)
    }

    @Test
    fun theDirectionTurnsWithTheLayout() {
        show(SENT.copy(incoming = request(), answer = true), LayoutDirection.Rtl)
        compose.onNodeWithText(YOURS).assertIsDisplayed()
        compose.onNodeWithText(THEIRS).assertIsDisplayed()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/request_cards_rtl.png")
    }

    private companion object {
        val SENT =
            InboxState(
                hasContact = true,
                outgoing = true,
                outgoingKind = RequestKind.ContactCheck,
            )
    }
}
