// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val OVERSIZED_CODE = 257

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ru-rRU-w390dp-h844dp-xxhdpi")
class RemoteStepsTest {
    @get:Rule val protect = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createComposeRule()
    private val own = "pact-check1:" + List(16) { "12345678" }.joinToString(" ")
    private val peer = own.replace("12345678", "abcdef12")

    @Test
    fun codesMustBeCompleteDirectionalAndCurrent() {
        assertNull(RemoteInput.read(peer, own, true).error)
        assertEquals(R.string.remote_own, RemoteInput.read(own, own, true).error)
        for (bad in
            listOf(
                peer.dropLast(1),
                peer + " ",
                peer.uppercase(),
                peer.replace("check1", "check2"),
            )) {
            assertEquals(R.string.remote_bad1, RemoteInput.read(bad, own, true).error)
        }
        assertEquals(R.string.remote_bad2, RemoteInput.read(peer, own, false).error)
        assertEquals("", RemoteInput.read("x".repeat(OVERSIZED_CODE), own, true).text)
        assertEquals(InviteName.Reply, InviteName.forStage("first"))
        assertEquals(InviteName.Intro, InviteName.forStage("second"))
        assertEquals(InviteName.Receipt.label, InviteName.forStage("saved")?.label)
        assertNull(InviteName.forStage("unknown"))
    }

    @Test
    fun selectedChannelsInRussian() {
        lateinit var content: View
        compose.setContent {
            val view = LocalView.current
            SideEffect { content = view }
            Themed {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RemotePlan(Chat.Telegram, Chat.Signal) { _, _ -> }
                }
            }
        }
        compose.onNodeWithText("Telegram · секретный чат").assertIsSelected()
        compose.onAllNodesWithText("Signal")[1].assertIsSelected()
        compose.onNodeWithText("Продолжить с этим выбором").assertIsDisplayed().assertIsEnabled()
        val image = compose.runOnIdle {
            Bitmap.createBitmap(content.width, content.height, Bitmap.Config.ARGB_8888).also {
                content.draw(Canvas(it))
            }
        }
        image.captureRoboImage("src/test/screenshots/remote_plan_ru.png")
    }

    @Test
    fun differentChannelsAndExplicitAppleOption() {
        var result = ""
        compose.setContent {
            Themed {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RemotePlan(Chat.Telegram, null) { files, check ->
                        result = files.channel + check.channel
                    }
                }
            }
        }
        val next = compose.onNodeWithText("Продолжить с этим выбором")
        next.assertIsNotEnabled()
        compose.onNodeWithText("iMessage").assertDoesNotExist()
        compose.onNodeWithText("Telegram · секретный чат").assertIsSelected()
        compose.onAllNodesWithText("Signal")[1].performClick().assertIsSelected()
        next.assertIsEnabled()
        next.performScrollTo().performClick()
        assertEquals("TelegramSignal", result)
        compose.onAllNodesWithText("Signal")[0].performScrollTo().performClick()
        next.assertIsNotEnabled()
        compose
            .onAllNodesWithText("Есть отдельное устройство Apple")[1]
            .performScrollTo()
            .performClick()
        compose.onNodeWithText("iMessage").performClick().assertIsSelected()
    }

    @Test
    fun inputChangeClearsAttestationAndCannotSubmitOldCode() {
        var submitted = ""
        compose.setContent {
            Themed {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RemoteCheck(true, own, Chat.Signal, "") { submitted = it.decodeToString() }
                }
            }
        }
        val input = compose.onNodeWithText("Код от контакта")
        val submit = compose.onNodeWithText("Сверить код целиком")
        val consent = compose.onNodeWithText("Этот код получен", substring = true)
        input.performTextReplacement(peer)
        submit.assertIsNotEnabled()
        consent.performScrollTo().performClick()
        submit.assertIsEnabled()
        input.performTextReplacement("a".repeat(OVERSIZED_CODE))
        submit.assertIsNotEnabled()
        input.performTextReplacement(peer)
        submit.assertIsNotEnabled()
        consent.performScrollTo().performClick()
        submit.performScrollTo().performClick()
        assertEquals(peer, submitted)
    }

    @Test
    fun checkAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent {
            Themed {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RemoteCheck(true, own, Chat.Signal, "") {}
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/remote_check_large_ru.png")
        compose.onNodeWithText("Сверить код целиком").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun closeRequiresConfirmationAndCanBeCancelled() {
        var closed = 0
        compose.setContent { Themed { EndInvitation("saved") { closed++ } } }
        val finish = compose.onNodeWithText("Закрыть обмен")
        finish.performClick()
        compose.onNodeWithText("Контакт останется", substring = true).assertExists()
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(0, closed)
        finish.performClick()
        compose
            .onNode(hasText("Закрыть обмен") and hasClickAction() and hasAnyAncestor(isDialog()))
            .performClick()
        assertEquals(1, closed)
    }

    @Test
    @Config(qualifiers = "en-rUS-w390dp-h844dp-xxhdpi")
    fun secondCheckShowsOnlyTheChosenGuideAndRequiresReview() {
        var signed = ""
        val second = peer.replace("check1", "check2")
        compose.setContent {
            Themed {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RemoteCheck(
                        false,
                        own.replace("check1", "check2"),
                        Chat.Telegram,
                        "Test phone",
                    ) {
                        signed = it.decodeToString()
                    }
                }
            }
        }
        compose.onNodeWithText("How to choose a chat").performClick()
        compose.onNodeWithText("original secret chat", substring = true).assertExists()
        compose.onNodeWithText("Signal", substring = true).assertDoesNotExist()
        compose.onNodeWithText("iMessage", substring = true).assertDoesNotExist()
        val input = compose.onNodeWithText("Code from the other person")
        val sign = compose.onNodeWithText("Check and sign for contact checks only")
        input.performTextReplacement(peer)
        sign.assertIsNotEnabled()
        input.performTextReplacement(second)
        compose.onNodeWithText("I received", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Test phone").performScrollTo().assertExists()
        sign.performScrollTo().performClick()
        assertEquals(second, signed)
    }
}
