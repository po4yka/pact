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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.DeviceRemoval
import dev.po4yka.pact.core.ffi.SavedDevice
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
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
    }

    private fun scrollTo(text: String) =
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))

    @Test
    fun aBlockedDeviceIsRemovedOnlyAfterTheConfirmation() {
        val directory = Directory()
        directory.saved = persistentListOf(device(9, "Lost", DeviceRemoval.Allowed))
        open(directory)
        scrollTo("Remove from this phone")
        compose.onNodeWithText("Remove from this phone").performClick()
        assertEquals(1, directory.saved.size)
        compose
            .onNode(
                hasText("Remove from this phone") and
                    hasAnyAncestor(isDialog()) and
                    hasClickAction(),
            )
            .performClick()
        compose.waitForIdle()
        assertEquals(0, directory.saved.size)
        compose.onNodeWithText("Blocked devices").assertDoesNotExist()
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
