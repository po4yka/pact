// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.Freshness
import dev.po4yka.pact.core.ffi.SavedContact
import java.time.Clock
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val RU = "ru-rRU-w390dp-h1200dp-xxhdpi"

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1200dp-xxhdpi")
class SendScreenTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private var sent = 0

    private fun show(
        kind: SendKind,
        first: Boolean,
        dark: Boolean = false,
        explained: Boolean = false,
    ) {
        compose.setContent {
            Themed(dark) {
                SendScreen(kind, { first }, { sent++ }, {}, explanationShown = explained)
            }
        }
    }

    @Test
    fun recipientIsShownBeforeTheShareAction() {
        val id = "01234567 89abcdef 01234567 89abcdef 01234567 89abcdef 01234567 89abcdef"
        compose.setContent {
            Themed {
                SendScreen(
                    SendKind.Answer,
                    { false },
                    { sent++ },
                    {},
                    contact = SavedContact(byteArrayOf(1), "Phone", id),
                )
            }
        }
        compose.onNodeWithText("Phone").assertIsDisplayed()
        compose.onNodeWithText(id.filterNot(Char::isWhitespace)).assertIsDisplayed()
        compose.onNodeWithText("Share text").assertIsDisplayed()
        compose.onRoot().captureRoboImage("$SHOTS/send_recipient.png")
        assertEquals(0, sent)
    }

    @Test
    fun theSendScreenStatesTheTimeLimit() {
        compose.setContent {
            CompositionLocalProvider(LocalReviewClock provides Clock.fixed(NOW, ZoneOffset.UTC)) {
                Themed {
                    SendScreen(
                        SendKind.Request,
                        { false },
                        { sent++ },
                        {},
                        deadline = SentDeadline(Freshness.Interactive, NOW.plusSeconds(270)),
                    )
                }
            }
        }
        compose.onNodeWithText("The request ends in 4 minutes").assertIsDisplayed()
    }

    @Test
    fun anUnknownSenderDialogClosesWithoutTheNameOfARequest() {
        val model = InboxModel(Directory(), CoroutineScope(EmptyCoroutineContext))
        compose.setContent { Themed { ArrivalDialog(Arrival(byteArrayOf(1), null), model) } }
        compose.onNodeWithText("Close").assertIsDisplayed()
        compose.onNodeWithText("Close the request").assertDoesNotExist()
    }

    @Test
    fun aLaterSendShowsTheShortLineAndSendsAtOnce() {
        show(SendKind.Request, first = false)
        compose.onNodeWithText("Send the request").assertIsDisplayed()
        compose
            .onNodeWithText(
                "The other app sees who receives your Pact data.",
            )
            .assertIsDisplayed()
        compose.onNodeWithText("Trial format. Use test data only.").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/send_request.png")
        compose.onNodeWithText("Share text").performClick()
        assertEquals(1, sent)
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianAnswerSendScreenInTheDarkTheme() {
        show(SendKind.Answer, first = false, dark = true)
        compose.onNodeWithText("Отправка ответа").assertIsDisplayed()
        compose
            .onNodeWithText("Пробный формат. Используйте только тестовые данные.")
            .assertIsDisplayed()
        compose.onNodeWithText("Поделиться текстом").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/send_answer_ru_dark.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun theSendScreenAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(SendKind.Answer, first = false)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/send_answer_large.png")
    }

    @Test
    fun theFirstSendAsksBeforeTheShareSheetAndCancelSendsNothing() {
        show(SendKind.Request, first = true)
        compose.onNodeWithText("Share text").performClick()
        assertEquals(0, sent)
        compose.onNodeWithText("Before you send").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, sent)
        compose.onNodeWithText("Share text").performClick()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1, sent)
    }

    @Test
    fun theFullExplanation() {
        show(SendKind.Request, first = true, explained = true)
        compose.onNodeWithText("Before you send").assertIsDisplayed()
        compose.onNode(isDialog()).assertAccessible()
        captureDialog("$SHOTS/send_explanation.png")
    }

    @Test
    @Config(qualifiers = RU)
    fun theRussianExplanationInTheDarkTheme() {
        show(SendKind.Request, first = true, dark = true, explained = true)
        compose.onNodeWithText("Перед отправкой").assertIsDisplayed()
        compose.onNodeWithText("Продолжить").assertIsDisplayed()
        compose.onNode(isDialog()).assertAccessible()
        captureDialog("$SHOTS/send_explanation_ru_dark.png")
    }

    @Test
    @Config(qualifiers = "w390dp-h2400dp-xxhdpi")
    fun theExplanationAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show(SendKind.Request, first = true, explained = true)
        compose.onNode(isDialog()).assertAccessible()
        captureDialog("$SHOTS/send_explanation_large.png")
    }
}
