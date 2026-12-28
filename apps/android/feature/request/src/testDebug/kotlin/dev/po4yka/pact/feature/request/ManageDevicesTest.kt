// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.PersistentRequests
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class ManageDevicesTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private val engine =
        object :
            PersistentRequests by Directory(),
            DeviceEnrollment by unexpected<DeviceEnrollment>(),
            ArchiveOperations by unexpected<ArchiveOperations>() {}

    private lateinit var model: InboxModel

    private fun show(directory: Boolean = true) {
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            val transfers = transferSlots(model, null, {}, platform, TransferHaptics(true) {})
            Themed { RequestsHost(model, directory = directory, transfers = transfers) }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.directory.openManage() }
    }

    /** A shared file opens Requests, and only the inbox shows the file. */
    @Test
    fun theRequestsDestinationShowsTheInbox() {
        show(directory = false)
        compose.runOnIdle { assertEquals(RequestRoute.Inbox, model.route.value) }
        compose.onNodeWithText("Manage devices and recovery").assertDoesNotExist()
    }

    @Test
    fun theScreenKeepsTheMessageOfTheDirectory() {
        show()
        compose.runOnIdle { model.back() }
        compose.runOnIdle { model.refresh(InboxMessage.RecoveryKeyLost) }
        compose.runOnIdle { model.directory.openManage() }
        compose.runOnIdle {
            assertEquals(RequestRoute.Manage, model.route.value)
            assertEquals(InboxMessage.RecoveryKeyLost, model.state.value.message)
        }
        compose.onNodeWithText("recovery key", substring = true).assertIsDisplayed()
    }

    @Test
    fun theToolsHaveTheirOwnScreen() {
        show()
        compose.onNodeWithText("Manage devices and recovery").assertIsDisplayed()
        compose.onNodeWithText("Create encrypted archive").assertIsDisplayed()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/manage_devices.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h1400dp-xxhdpi", fontScale = 2f)
    fun theToolsWithLargeRussianText() {
        show()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/manage_devices_ru_large.png")
    }
}
