// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.DeviceRemoval
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RemoteCommand
import dev.po4yka.pact.core.ffi.RemotePairing
import dev.po4yka.pact.core.ffi.RemoteProgress
import dev.po4yka.pact.core.ffi.SavedContact
import dev.po4yka.pact.core.ffi.SavedDevice
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PAIR = "Pair with a contact"
private const val REMOTE = "Add a contact remotely"
private const val MANAGE = "Manage devices and recovery"
private const val LOSS = "If you lose your phone"
private const val PREPARE = "Prepare a revocation code"
private const val CHECK = "Check a revocation code"

private fun saved(blocked: Boolean) =
    SavedDevice(byteArrayOf(1), "Phone", "A", blocked, DeviceRemoval.Allowed)

internal fun ComposeContentTestRule.assertOrder(vararg rows: String) {
    val tops = rows.map { onNodeWithText(it).getUnclippedBoundsInRoot().top }
    assertEquals(tops.sorted().distinct(), tops)
}

/** The tools below the contacts: their order, their conditions and the actions behind them. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1800dp-xxhdpi")
class DirectoryToolsTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private val directory = Directory()
    private var identity = true
    private var stage = ""
    private var contacts = persistentListOf(directory.first)
    private val commands = mutableListOf<RemoteCommand>()
    private var input by mutableStateOf<IncomingTransfer?>(null)
    private val engine =
        object : PersistentRequests by directory, RemotePairing {
            override suspend fun hasIdentity() = identity

            override suspend fun remoteStage() = stage

            override suspend fun contacts() = contacts

            override suspend fun remote(
                command: RemoteCommand,
                bytes: ByteArray,
                text: String,
                witness: SavedContact?,
            ): RemoteProgress {
                commands += command
                awaitCancellation()
            }
        }
    private lateinit var model: InboxModel

    private fun show(directory: Boolean = true) {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            val transfers =
                transferSlots(model, input, { input = null }, platform, TransferHaptics(true) {})
            Themed {
                RequestsHost(
                    model,
                    directory = directory,
                    qrMatrix = ::fakeQrMatrix,
                    scanner = PLACEHOLDER_SCANNER,
                    transfers = transfers,
                )
            }
        }
        compose.runOnIdle { model.unlock() }
    }

    @Test
    fun theToolsFollowTheContactsInOrder() {
        directory.saved = persistentListOf(saved(blocked = false))
        show()
        val details = hasContentDescription("Contact details and history · Phone · A")
        val contact = compose.onNode(details).getUnclippedBoundsInRoot()
        assertTrue(contact.bottom <= compose.onNodeWithText(PAIR).getUnclippedBoundsInRoot().top)
        compose.assertOrder(PAIR, REMOTE, MANAGE, LOSS, PREPARE, CHECK)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/directory_tools.png")
    }

    @Test
    fun eachRowKeepsItsAction() {
        directory.saved = persistentListOf(saved(blocked = false))
        show()
        compose.onNodeWithText("Scan emergency copy").assertDoesNotExist()
        compose.onNodeWithText(MANAGE).performClick()
        compose.runOnIdle { assertEquals(RequestRoute.Manage, model.route.value) }
        compose.onNodeWithText("Scan emergency copy").assertIsDisplayed()
        compose.onNodeWithText(PAIR).assertDoesNotExist()
        compose.runOnIdle { model.back() }
        compose.onNodeWithText("Scan emergency copy").assertDoesNotExist()
        compose.onNodeWithText(LOSS).performClick()
        compose.onNodeWithText("My phone is lost").assertIsDisplayed()
        compose.onNodeWithText(CHECK).performClick()
        compose.runOnIdle { assertEquals(RequestRoute.Check, model.route.value) }
        compose.runOnIdle { model.back() }
        compose.onNodeWithText(PAIR).performClick()
        compose.runOnIdle { assertTrue(model.route.value is RequestRoute.Pairing) }
    }

    @Test
    fun theRemoteRowStartsTheRemotePairing() {
        show()
        compose.onNodeWithText(REMOTE).performClick()
        compose.runOnIdle { assertEquals(listOf(RemoteCommand.RESUME), commands) }
    }

    /** Pact shows the key one time only, so the notice must not depend on the scroll position. */
    @Test
    @Config(qualifiers = "w390dp-h400dp-xxhdpi")
    fun theRecoveryKeyShowsWhileTheToolsAreOffTheScreen() {
        show()
        compose.onNodeWithText(MANAGE).assertDoesNotExist()
        compose.runOnIdle { model.recoveryKey.value = "0123456789abcdef" }
        compose.onNodeWithText("01234567 89abcdef").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { model.directory.openManage() }
        compose.runOnIdle { assertEquals(RequestRoute.Manage, model.route.value) }
        compose.onNodeWithText("01234567 89abcdef").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theRequestsLeaveTheCheckToContacts() {
        contacts = persistentListOf()
        directory.saved = persistentListOf(saved(blocked = true))
        show(directory = false)
        compose.onNodeWithText(PREPARE).assertIsDisplayed()
        compose.onNodeWithText(CHECK).assertDoesNotExist()
        compose.onNodeWithText(MANAGE).assertDoesNotExist()
    }

    @Test
    fun aBlockedDeviceIsSufficientForTheCheck() {
        contacts = persistentListOf()
        directory.saved = persistentListOf(saved(blocked = true))
        show()
        compose.assertOrder(PAIR, REMOTE, "Blocked devices", MANAGE, LOSS, PREPARE, CHECK)
    }

    @Test
    fun aPhoneWithoutAKeyHasNoRevocationTools() {
        contacts = persistentListOf()
        identity = false
        show()
        compose.assertOrder(PAIR, REMOTE, MANAGE, LOSS)
        compose.onNodeWithText(PREPARE).assertDoesNotExist()
        compose.onNodeWithText(CHECK).assertDoesNotExist()
    }

    @Test
    fun anUnfinishedRemotePairingContinuesInTheSameRow() {
        stage = "reply"
        show()
        compose.onNodeWithText(REMOTE).assertDoesNotExist()
        compose.onNodeWithText("Contact checks only", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Resume remote pairing").performClick()
        compose.runOnIdle { assertEquals(listOf(RemoteCommand.RESUME), commands) }
    }

    @Test
    fun aReceivedInvitationStaysAboveTheContacts() {
        input = IncomingTransfer(Uri.parse("content://invitation/1"), null, invitation = true)
        show()
        val review = compose.onNodeWithText("Review received file").getUnclippedBoundsInRoot()
        val contact = hasContentDescription("Contact details and history · Phone · A")
        compose.onNodeWithText(REMOTE).assertDoesNotExist()
        assertTrue(review.bottom <= compose.onNode(contact).getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Review received file").assertDoesNotExist()
        assertEquals(null, input)
        compose.onNodeWithText(REMOTE).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1800dp-xxhdpi", fontScale = 2f)
    fun theToolsWithLargeRussianText() {
        contacts = persistentListOf()
        directory.saved = persistentListOf(saved(blocked = true))
        show()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/directory_tools_ru_large.png")
    }
}
