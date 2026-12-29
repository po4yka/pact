// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.DeviceRemoval
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RevocationPreview
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SavedDevice
import dev.po4yka.pact.core.ffi.TransferPacket
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val NOT_CODE = "This is not a Pact revocation code."
private const val UNVERIFIED = "Pact could not verify the signed revocation for a saved device."
private const val ASK = "Ask your contact for the full code."
private const val BLOCKED = "Pact blocked the device on this phone"
private const val FINGERPRINT = "2abb36f176f54a939dff487d7f9d6ac152daa354a0cad8848b696dce99ee1186"
private const val CONFIRM = "Apply this signed revocation?"

/** The screen in its host, with a core whose answers a test can change. */
open class RevocationCheckHost {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    internal val directory =
        Directory().apply {
            saved =
                persistentListOf(
                    SavedDevice(byteArrayOf(2), "Phone", "B", false, DeviceRemoval.Allowed),
                )
        }
    internal var verifies = true
    internal var applies = true
    internal var answer: CompletableDeferred<Unit>? = null
    internal var input by mutableStateOf<IncomingTransfer?>(null)
    private val engine =
        object : PersistentRequests by directory {
            override suspend fun previewRevocation(event: ByteArray): RevocationPreview {
                answer?.await()
                if (!verifies) throw RequestException(RequestFailure.Stale)
                val device = SavedContact(byteArrayOf(2), "Phone", FINGERPRINT)
                return RevocationPreview(event, device)
            }

            override suspend fun applyRevocation(preview: RevocationPreview) {
                if (!applies) throw RequestException(RequestFailure.Stale)
                assertEquals(FINGERPRINT, preview.deviceId)
                directory.applyRevocation(directory.previewRevocation(byteArrayOf(1)))
            }
        }
    internal lateinit var model: InboxModel

    internal var contacts by mutableStateOf(true)

    internal fun open(tools: Boolean = true) {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            val transfers =
                transferSlots(model, input, { input = null }, platform, TransferHaptics(true) {})
            Themed {
                RequestsHost(
                    model,
                    directory = contacts,
                    transfers = transfers.takeIf { tools },
                )
            }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.directory.openCheck() }
        assertRoute(RequestRoute.Check)
    }

    internal fun assertRoute(route: RequestRoute) = compose.runOnIdle {
        assertEquals(route, model.route.value)
    }

    internal fun clipboard(): ClipboardManager =
        ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(ClipboardManager::class.java)

    internal fun paste(text: String) {
        clipboard().setPrimaryClip(ClipData.newPlainText("", text))
        compose.onNodeWithText("Paste the code").performClick()
        compose.waitForIdle()
    }

    internal fun code() = RevocationText.encode(byteArrayOf(1))

    internal fun block() =
        compose.onNode(hasText("Block this device") and hasAnyAncestor(isDialog())).performClick()
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RevocationCheckTest : RevocationCheckHost() {
    @Test
    fun theScreenExplainsTheWaysToGiveACode() {
        open()
        compose.assertOrder(
            "For a lost phone of a contact",
            "Paste the code",
            "Open a .pact file",
            "Pact changes nothing until you confirm.",
            "Printed emergency copy",
            "Scan emergency copy",
        )
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_check.png")
    }

    @Test
    fun eachErrorHasItsOwnTextBelowThePaste() {
        open()
        paste("hello")
        compose.onNodeWithText(NOT_CODE).assertIsDisplayed()
        compose.onNodeWithText(ASK).assertIsDisplayed()
        verifies = false
        paste(code())
        compose.onNodeWithText(NOT_CODE).assertDoesNotExist()
        compose.assertOrder("Paste the code", UNVERIFIED, "Open a .pact file")
        compose.onNodeWithText(ASK).assertIsDisplayed()
        compose.runOnIdle { model.back() }
        assertRoute(RequestRoute.Inbox)
        compose.onNodeWithText(UNVERIFIED).assertDoesNotExist()
    }

    /** The model gives the error, because a tap would leave its highlight in the image. */
    @Test
    fun theErrorIsAccessible() {
        verifies = false
        open()
        compose.runOnIdle { model.previewRevocation(byteArrayOf(1)) }
        compose.onNodeWithText(UNVERIFIED).assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_check_error.png")
    }

    @Test
    fun aCodeBlocksTheDeviceOnlyAfterTheConfirmation() {
        open()
        paste("  ${code()}\n")
        compose.onNodeWithText(CONFIRM).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(2, model.book.value?.devices?.size) }
        assertRoute(RequestRoute.Check)
        paste(code())
        block()
        compose.runOnIdle { assertEquals(listOf(directory.first), model.book.value?.devices) }
        compose.assertOrder("Phone", "Revoked", BLOCKED, "Done")
        compose.onNodeWithText("Paste the code").assertDoesNotExist()
        compose.onNodeWithText("Done").performClick()
        assertRoute(RequestRoute.Inbox)
        compose.onNodeWithText("$BLOCKED.").assertDoesNotExist()
    }

    @Test
    fun aFailedBlockStaysOnTheScreenWithItsError() {
        applies = false
        open()
        paste(code())
        block()
        assertRoute(RequestRoute.Check)
        compose
            .onNodeWithText("Pact could not confirm the revocation.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText(ASK).assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, model.book.value?.devices?.size) }
    }

    @Test
    fun aFileOpensTheSameConfirmation() {
        open()
        compose.runOnIdle {
            model.checkFile(checkNotNull(model.book.value), TransferPacket(byteArrayOf(1), false))
        }
        compose.onNodeWithText(NOT_CODE).assertIsDisplayed()
        compose.onNodeWithText(CONFIRM).assertDoesNotExist()
        compose.runOnIdle {
            model.checkFile(checkNotNull(model.book.value), TransferPacket(byteArrayOf(1), true))
        }
        compose.onNodeWithText(CONFIRM).assertIsDisplayed()
        compose.onNodeWithText(NOT_CODE).assertDoesNotExist()
    }

    /** Only the inbox shows a file that comes from another app. */
    @Test
    fun aNewFileClosesTheScreen() {
        open()
        paste(code())
        compose.onNodeWithText(CONFIRM).assertIsDisplayed()
        compose.runOnIdle {
            input = IncomingTransfer(Uri.parse("content://files/1"), null)
            contacts = false
        }
        assertRoute(RequestRoute.Inbox)
        compose.onNodeWithText("Open shared data").assertExists()
        compose.onNodeWithText(CONFIRM).assertDoesNotExist()
        compose.runOnIdle { assertNull(model.revocation.value) }
    }

    /** A build without the trial tools has only the paste. */
    @Test
    fun theScreenWorksWithoutTheTools() {
        open(tools = false)
        compose.onNodeWithText("Open a .pact file").assertDoesNotExist()
        compose.onNodeWithText("Scan emergency copy").assertDoesNotExist()
        paste(code())
        compose.onNodeWithText(CONFIRM).assertIsDisplayed()
    }

    @Test
    fun aLateResultDoesNotShowOnTheList() {
        open()
        verifies = false
        answer = CompletableDeferred()
        paste(code())
        compose.runOnIdle { model.back() }
        compose.runOnIdle { answer?.complete(Unit) }
        assertRoute(RequestRoute.Inbox)
        compose.runOnIdle { assertNull(model.state.value.message) }
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1800dp-xxhdpi", fontScale = 2f)
    fun theErrorWithLargeRussianText() {
        open()
        compose.runOnIdle { model.previewRevocation(null) }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_check_ru_large.png")
    }
}

/** The confirmation and the result, with the fingerprint length of a real device. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class RevocationResultTest : RevocationCheckHost() {
    private fun preview() {
        open()
        compose.runOnIdle { model.previewRevocation(byteArrayOf(1)) }
    }

    private fun result() {
        preview()
        compose.runOnIdle { model.applyRevocation(checkNotNull(model.revocation.value)) }
    }

    @Test
    fun theConfirmationShowsTheDeviceAndTheEffect() {
        preview()
        compose.assertOrder(
            CONFIRM,
            "Phone",
            "Device fingerprint",
            "Pact verified the signature",
            "This phone will block the device",
        )
        compose.onNode(isDialog()).captureRoboImage("src/test/screenshots/revocation_confirm.png")
        compose.onNodeWithContentDescription(FINGERPRINT, substring = true).performClick()
        val clip = clipboard().primaryClip?.getItemAt(0)?.text.toString()
        assertEquals(FINGERPRINT, clip)
        compose.onNodeWithText(CONFIRM).assertIsDisplayed()
    }

    @Test
    fun theResultShowsTheBlockedDevice() {
        result()
        compose.onNodeWithText("Revoked").assertIsDisplayed()
        compose
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, BLOCKED))
            .assertExists()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_result.png")
        compose.runOnIdle { model.lock() }
        assertRoute(RequestRoute.Inbox)
        compose.onNodeWithText("Revoked").assertDoesNotExist()
    }

    /** The core cancels the open requests of the device, so the old count is wrong. */
    @Test
    fun theBlockRefreshesTheCountOfOpenRequests() {
        preview()
        val counts = mutableListOf<Int>()
        compose.runOnIdle { model.badgeForSession { count, _ -> counts.add(count) } }
        compose.runOnIdle { model.applyRevocation(checkNotNull(model.revocation.value)) }
        compose.runOnIdle { assertEquals(listOf(0), counts) }
    }

    /** Only the inbox shows a file that comes from another app. */
    @Test
    fun theResultLeavesRequestsToTheInbox() {
        result()
        compose.runOnIdle { contacts = false }
        assertRoute(RequestRoute.Inbox)
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1800dp-xxhdpi", fontScale = 2f)
    fun theResultWithLargeRussianText() {
        result()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/revocation_result_ru_large.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1800dp-xxhdpi", fontScale = 2f)
    fun theConfirmationWithLargeRussianText() {
        preview()
        compose
            .onNode(isDialog())
            .captureRoboImage("src/test/screenshots/revocation_confirm_ru_large.png")
    }
}
