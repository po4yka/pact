// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.SignedAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val RU = "ru-rRU-w390dp-h1200dp-xxhdpi"
private val CONTACT = InboxState(hasContact = true)
private val FULL =
    InboxState(hasContact = true, incoming = request(), outgoing = true, answer = true)

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class InboxScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private var pasted: List<String?> = emptyList()
    private var contactChecks = 0

    private var endings = 0

    private var opened = 0

    private fun show(
        state: InboxState,
        label: String,
        dark: Boolean = false,
        canEnd: Boolean = false,
    ) {
        val actions =
            InboxActions(
                { opened++ },
                {},
                {},
                { contactChecks++ },
                { pasted = pasted + it },
                if (canEnd) ({ endings++ }) else null,
            )
        compose.setContent { Themed(dark) { InboxScreen(state, label, actions) } }
    }

    @Test
    fun withoutAContactTheInboxHasATitleASentenceAndNoAction() {
        show(InboxState(), "Paired device")
        compose.onNodeWithText("Requests").assertIsDisplayed()
        compose.onNodeWithText("No contacts yet").assertIsDisplayed()
        compose
            .onNodeWithText("Pair with a contact in person to send and receive requests.")
            .assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTextCount("Paste from a message"))
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_no_contact.png")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianInboxWithoutAContact() {
        show(InboxState(), "Сопряжённое устройство", dark = true)
        compose.onNodeWithText("Запросы").assertIsDisplayed()
        compose.onNodeWithText("Выполните сопряжение", substring = true).assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_no_contact_ru_dark.png")
    }

    @Test
    fun anEmptyInboxWithAContactOffersTheTwoActions() {
        show(CONTACT, "Paired device")
        compose.onNodeWithText("No requests.").assertIsDisplayed()
        compose.onNodeWithText("Paste from a message").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_empty.png")
        compose.onNodeWithText("Send a contact check").performClick()
        assertEquals(1, contactChecks)
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianEmptyInbox() {
        show(CONTACT, "Сопряжённое устройство")
        compose.onNodeWithText("Запросов нет.").assertIsDisplayed()
        compose.onNodeWithText("Отправить проверку контакта").assertIsDisplayed()
        compose.onNodeWithText("Вставить из сообщения").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_empty_ru.png")
    }

    @Test
    fun anOpenRequestOfThePeerHidesTheContactCheck() {
        show(CONTACT.copy(incoming = request()), "Paired device")
        compose.onNodeWithText("Contact check from Paired device").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTextCount("Send a contact check"))
        compose.onNodeWithText("Paste from a message").assertIsDisplayed()
        compose.onRoot().assertAccessible()
    }

    @Test
    fun theIncomingRowEndsWithADisclosureSymbolThatTalkBackDoesNotRead() {
        show(CONTACT.copy(incoming = request()), "Paired device")
        val symbol = compose.onNodeWithTag(INBOX_DISCLOSURE_TAG, useUnmergedTree = true)
        symbol.assertIsDisplayed()
        symbol.assert(
            hasAnyAncestor(
                SemanticsMatcher("opens the review") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Review the request"
                },
            ),
        )
        assertEquals(
            1,
            compose
                .onAllNodes(hasClickAction() and hasText("Contact check from Paired device"))
                .fetchSemanticsNodes()
                .size,
        )
        assertEquals(
            null,
            symbol.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription),
        )
        symbol.performClick()
        assertEquals(1, opened)
        compose.onRoot().assertAccessible()
    }

    @Test
    fun theRowsKeepTheOrderIncomingOutgoingAnswer() {
        show(FULL, "Paired device")
        compose.onNodeWithText("Contact check from Paired device").assertIsDisplayed()
        compose.onNodeWithText("The request ends in 4 minutes").assertIsDisplayed()
        compose.onNodeWithText("Contact check for Paired device").assertIsDisplayed()
        compose
            .onNodeWithText(
                "No answer yet. When you get it, paste it or open its file in Requests.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Your answer to Paired device").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithTextCount("Send a contact check"))
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_rows.png")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianRowsInTheDarkTheme() {
        show(FULL, "Сопряжённое устройство", dark = true)
        compose.onNodeWithText("Проверка контакта от: Сопряжённое устройство").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Ответа пока нет. Когда получите его, вставьте его или откройте файл в разделе «Запросы».",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Ваш ответ для: Сопряжённое устройство").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_rows_ru_dark.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun theRowsAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(FULL, "Paired device")
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_rows_large.png")
    }

    @Test
    fun aPasteErrorShowsTheMessageAboveTheRows() {
        show(CONTACT.copy(message = InboxMessage.NothingUsable), "Paired device")
        compose
            .onNodeWithText(
                "The clipboard has no Pact request or answer. If it is a revocation code, open Contacts and tap “Check a revocation code”.",
            )
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_paste_error.png")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianRejectedMessageNamesTheContact() {
        show(CONTACT.copy(message = InboxMessage.CouldNotOpen), "Сопряжённое устройство")
        compose
            .onNodeWithText(
                "Pact не удалось открыть это сообщение. Сеанс с контактом «Сопряжённое устройство» завершён.",
            )
            .assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_paste_rejected_ru.png")
    }

    @Test
    fun theEndSessionActionIsHiddenWithoutTheActionOrWithoutAContactOrState() {
        show(CONTACT, "Paired device")
        assertEquals(0, compose.onAllNodesWithTextCount("End session"))
    }

    @Test
    fun theEndSessionActionIsHiddenForAnInboxWithoutAContact() {
        show(InboxState(), "Paired device", canEnd = true)
        assertEquals(0, compose.onAllNodesWithTextCount("End session"))
    }

    @Test
    fun theEndSessionActionShowsLastBelowPaste() {
        show(FULL, "Paired device", canEnd = true)
        val paste = compose.onNodeWithText("Paste from a message").fetchSemanticsNode()
        val end = compose.onNodeWithText("End session").fetchSemanticsNode()
        assertTrue(end.boundsInRoot.top >= paste.boundsInRoot.bottom)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/inbox_end_session.png")
    }

    @Test
    fun confirmingTheDialogEndsTheSession() {
        show(CONTACT, "Paired device", canEnd = true)
        compose.onNodeWithText("End session").performClick()
        assertEquals(0, endings)
        compose.onNodeWithText("End the session?").assertIsDisplayed()
        compose.onNode(hasText("End session") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(1, endings)
        assertEquals(0, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size)
    }

    @Test
    fun cancellingTheDialogKeepsTheSession() {
        show(CONTACT, "Paired device", canEnd = true)
        compose.onNodeWithText("End session").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, endings)
        assertEquals(0, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianConfirmationOfTheEndInTheDarkTheme() {
        val actions = InboxActions({}, {}, {}, {}, {}, {})
        compose.setContent {
            Themed(dark = true) {
                InboxScreen(CONTACT, "Сопряжённое устройство", actions)
                EndSessionDialog(confirm = {}, cancel = {})
            }
        }
        compose.onNodeWithText("Завершить сеанс?").assertIsDisplayed()
        compose
            .onNodeWithText(
                "Pact забудет сопряжённое устройство и открытые запросы. Чтобы продолжить, выполните сопряжение снова.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Отмена").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(isDialog()).assertAccessible()
        captureDialog("$SHOTS/inbox_end_session_dialog_ru_dark.png")
    }

    @Test
    fun theClipboardIsReadOnlyWhenTheUserTapsPaste() {
        val context = RuntimeEnvironment.getApplication()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("text", "pact1:AQID"))
        show(CONTACT, "Paired device")
        assertEquals(emptyList<String?>(), pasted)
        compose.onNodeWithText("Paste from a message").performClick()
        assertEquals(listOf<String?>("pact1:AQID"), pasted)
    }

    @Test
    fun theSignedAnswerOffersToSendItBeforeReturning() {
        compose.setContent { SignedScreen() }
        compose.onNodeWithText("Send the answer").assertIsDisplayed()
        compose.onNodeWithText("Back to requests").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/signed_send.png")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianSignedAnswerInTheDarkTheme() {
        compose.setContent { SignedScreen(dark = true) }
        compose.onNodeWithText("Отправить ответ").assertIsDisplayed()
        compose.onNodeWithText("К запросам").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/signed_send_ru_dark.png")
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(
    text: String,
): Int = onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size

@Composable
private fun SignedScreen(dark: Boolean = false) {
    Themed(dark) {
        RequestScreen(
            model(),
            DecisionState.Signed(SignedAnswer(byteArrayOf(1), Decision.Approve)),
            NO_ACTIONS,
        )
    }
}
