// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.DeviceRemoval
import dev.po4yka.pact.core.ffi.SavedDevice
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val REMOVED = "Pact removed the device from this phone."

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class BlockedDevicesTest {
    @get:Rule(order = 0) val hideOverlayWindows = GrantHideOverlayWindowsRule()

    @get:Rule(order = 1) val compose = createComposeRule()

    private lateinit var model: InboxModel

    private fun device(id: Byte, name: String, removal: DeviceRemoval) =
        SavedDevice(byteArrayOf(id), name, "ID $id", blocked = true, removal)

    private fun open(directory: Directory) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(directory, scope, authorizeDirectory = { true }) }
            Themed { RequestsHost(model, directory = true) }
        }
        compose.onNodeWithText("Unlock contacts and requests").performClick()
        scrollTo("Blocked devices")
        compose.onNodeWithText("Blocked devices").performClick()
        compose.runOnIdle { assertEquals(RequestRoute.Blocked, model.route.value) }
    }

    private fun scrollTo(text: String) =
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))

    private fun removeTheFirst() {
        compose.onAllNodesWithText("Remove from this phone").onFirst().performClick()
        compose
            .onNode(
                hasText("Remove from this phone") and
                    hasAnyAncestor(isDialog()) and
                    hasClickAction(),
            )
            .performClick()
        compose.waitForIdle()
    }

    @Test
    fun aBlockedDeviceIsRemovedOnlyAfterTheConfirmation() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Allowed))
        open(directory)
        compose.onNodeWithText("Remove from this phone").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, directory.saved.size)
        removeTheFirst()
        assertEquals(0, directory.saved.size)
        assertEquals(RequestRoute.Inbox, model.route.value)
        compose.onNodeWithText(REMOVED).assertIsDisplayed()
        scrollTo("If you lose your phone")
        compose.onNodeWithText("Blocked devices").assertDoesNotExist()
    }

    @Test
    fun theScreenStaysOpenAfterARemovalAndClosesWithBack() {
        val directory = Directory()
        directory.saved =
            persistentListOf(
                device(8, "Lost", DeviceRemoval.Allowed),
                device(9, "Tablet", DeviceRemoval.Linked),
            )
        open(directory)
        removeTheFirst()
        assertEquals(listOf("Tablet"), directory.saved.map { it.name })
        assertEquals(RequestRoute.Blocked, model.route.value)
        compose.onNodeWithText(REMOVED).assertIsDisplayed()
        compose.onNodeWithText("Lost").assertDoesNotExist()
        compose.onNodeWithText("Tablet").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close the request").performClick()
        scrollTo("Blocked devices")
        compose.onNode(hasText("Blocked devices") and hasText("1")).performClick()
        compose.onNodeWithText(REMOVED).assertDoesNotExist()
        compose.runOnIdle { model.back() }
        compose.runOnIdle { assertEquals(RequestRoute.Inbox, model.route.value) }
    }

    @Test
    fun backKeepsThePositionOfTheContacts() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Allowed))
        open(directory)
        compose.runOnIdle { model.back() }
        compose.onNodeWithText("Blocked devices").assertIsDisplayed()
    }

    @Test
    fun aCallbackOfAnOldScreenDoesNothing() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Allowed))
        open(directory)
        var calls = 0
        compose.runOnIdle {
            val book = model.book.value
            model.withSelection(book) { calls++ }
            assertEquals(0, calls)
            model.withSelection(book, RequestRoute.Blocked) { calls++ }
            assertEquals(1, calls)
            model.back()
            model.withSelection(book, RequestRoute.Blocked) { calls++ }
            assertEquals(1, calls)
        }
    }

    @Test
    fun aLockClosesTheScreen() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Allowed))
        open(directory)
        compose.runOnIdle { model.lock() }
        compose.onNodeWithText("Lost").assertDoesNotExist()
        compose.onNodeWithText("Unlock contacts and requests").assertIsDisplayed()
    }

    @Test
    fun theScreenShowsWhatTheUserCanRemoveAndWhyPactKeepsTheRest() {
        val directory = Directory()
        directory.saved =
            persistentListOf(
                device(7, "Lost phone", DeviceRemoval.Allowed),
                device(8, "Old tablet", DeviceRemoval.Linked),
                device(9, "Work phone", DeviceRemoval.Revoked),
            )
        open(directory)
        for (reason in listOf("a link between two phones", "a signed revocation")) {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(reason, true))
            compose.onNodeWithText(reason, substring = true).assertIsDisplayed()
        }
        scrollTo("Lost phone")
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/blocked_devices.png")
    }

    @Test
    fun theLargeFingerprintOfABlockedDeviceClosesWithTheLock() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Revoked))
        open(directory)
        scrollTo("Lost")
        compose
            .onNodeWithContentDescription("Show device fingerprint in large text · Lost · ID 9")
            .performClick()
        for (text in listOf("Lost", "ID9")) {
            compose
                .onNode(hasText(text) and hasAnyAncestor(isDialog()), useUnmergedTree = true)
                .assertExists()
        }
        compose.onNodeWithText("Compare a copied code").assertDoesNotExist()
        compose.runOnIdle { model.lock() }
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun aSignedRevocationHasNoRemoveAction() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Revoked))
        open(directory)
        val reason = "Pact keeps this device because it has a signed revocation."
        scrollTo(reason)
        compose.onNodeWithText(reason).assertIsDisplayed()
        compose.onNodeWithText("Remove from this phone").assertDoesNotExist()
    }
}
