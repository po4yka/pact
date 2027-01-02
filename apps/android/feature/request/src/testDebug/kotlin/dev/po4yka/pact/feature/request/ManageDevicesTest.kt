// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.app.Application
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.SavedContact
import java.io.ByteArrayOutputStream
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1400dp-xxhdpi")
class ManageDevicesTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    private var identity = true
    private var contacts = persistentListOf(SavedContact(byteArrayOf(1), "Phone", "A"))
    private val engine =
        object :
            PersistentRequests by Directory(),
            DeviceEnrollment by unexpected<DeviceEnrollment>(),
            ArchiveOperations by unexpected<ArchiveOperations>() {
            override suspend fun snapshot(requested: SavedContact?) = composed(requested)

            override suspend fun hasIdentity() = identity

            override suspend fun contacts() = contacts
        }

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

    private fun assertAbsent(vararg rows: String) = rows.forEach {
        compose.onNodeWithText(it).assertDoesNotExist()
    }

    @Test
    fun aNewPhoneOffersOnlyRecovery() {
        identity = false
        contacts = persistentListOf()
        show()
        compose.assertOrder(ARCHIVE, "Restore archive", PAPER, SCAN)
        assertAbsent(PHONES, CONTACTS, LINK, TRUST, KEY, INTRODUCE, "Trust circle")
        assertAbsent(CREATE, "Recovered data")
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/manage_devices_new_phone.png")
    }

    @Test
    fun aPhoneWithNoContactsHidesTheToolsThatNeedOne() {
        contacts = persistentListOf()
        show()
        compose.assertOrder(PHONES, LINK, CONTACTS, "Trust circle", ARCHIVE, CREATE)
        assertAbsent(KEY, INTRODUCE, "Restore archive")
    }

    @Test
    fun anIntroductionNeedsAContactThatTheUserMet() {
        contacts = persistentListOf(SavedContact(byteArrayOf(1), "Phone", "A", remote = "Call"))
        show()
        compose.onNodeWithText(KEY).assertIsDisplayed()
        assertAbsent(INTRODUCE)
    }

    @Test
    fun theScreenHasNoNotificationSettings() {
        show()
        compose.onNodeWithText(LINK).assertIsDisplayed()
        assertAbsent("Enable request notifications", "Manage request notifications")
    }

    /** The question stays open until the file exists, so a cancelled save keeps the copy. */
    @Test
    fun aCheckedCopySavesAsAPactFile() {
        val uri = Uri.parse("content://files/1")
        val written = ByteArrayOutputStream()
        shadowOf(ApplicationProvider.getApplicationContext<Application>().contentResolver)
            .registerOutputStream(uri, written)
        var chosen: Uri? = null
        var closed = 0
        val notices = mutableListOf<Int>()
        val registry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    assertEquals("Pact.pact", input)
                    dispatchResult(requestCode, chosen)
                }
            }
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                Themed {
                    SendEmergencyCopy("A", { byteArrayOf(1, 2) }, { notices += it }) { closed++ }
                }
            }
        }
        compose.onNodeWithText("Save a .pact file").performClick()
        compose.runOnIdle { assertEquals(0, closed) }
        chosen = uri
        compose.onNodeWithText("Save a .pact file").performClick()
        compose.waitUntil { closed == 1 }
        assertArrayEquals(byteArrayOf(1, 2), written.toByteArray())
        assertEquals(listOf(R.string.transfer_saved), notices)
    }

    @Test
    fun aFailedShareKeepsTheQuestionOpen() {
        val notices = mutableListOf<Int>()
        var closed = 0
        compose.setContent {
            Themed {
                SendEmergencyCopy("A", { error("No file") }, { notices += it }) { closed++ }
            }
        }
        compose.onNode(hasText("Share revocation") and hasClickAction()).performClick()
        compose.runOnIdle {
            assertEquals(0, closed)
            assertEquals(listOf(R.string.transfer_error), notices)
        }
    }

    /** A shared file opens Requests, and only the inbox shows the file. */
    @Test
    fun theRequestsDestinationShowsTheInbox() {
        show(directory = false)
        compose.runOnIdle { assertEquals(RequestRoute.Inbox, model.route.value) }
        compose.onNodeWithText("Manage devices and recovery").assertDoesNotExist()
        compose.onNodeWithText("Enable request notifications").assertExists()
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
        compose.assertOrder(PHONES, LINK, TRUST, KEY, CONTACTS, INTRODUCE, "Trust circle")
        compose.assertOrder("Trust circle", ARCHIVE, CREATE, "Recovered data", PAPER, SCAN)
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/manage_devices.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h3000dp-xxhdpi", fontScale = 2f)
    fun theToolsWithLargeRussianText() {
        show()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/manage_devices_ru_large.png")
    }

    private companion object {
        const val PHONES = "My phones"
        const val LINK = "Link my devices"
        const val TRUST = "Trust history and permissions"
        const val KEY = "Change receive key"
        const val CONTACTS = "My contacts"
        const val INTRODUCE = "Introduce a linked phone"
        const val ARCHIVE = "Encrypted archive"
        const val CREATE = "Create encrypted archive"
        const val PAPER = "Printed emergency copy"
        const val SCAN = "Scan emergency copy"
    }
}
