// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.DeviceEnrollment
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.RecoveredData
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val RESTORE = "Restore archive"
private val WRONG_KEY = "0" + TEST_KEY.drop(1)

/** The restore of an archive on a new phone, from its file to the locked session. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1400dp-xxhdpi")
class RestoreArchiveTest {
    @get:Rule(order = 0) val overlays = GrantHideOverlayWindowsRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val archive = Uri.parse("content://test/archive")
    private val keys = mutableListOf<String>()
    private val engine =
        object :
            PersistentRequests by Directory(),
            DeviceEnrollment by unexpected<DeviceEnrollment>(),
            ArchiveOperations by unexpected<ArchiveOperations>() {
            override suspend fun snapshot(requested: SavedContact?) = composed(requested)

            override suspend fun hasIdentity() = false

            override suspend fun contacts() = persistentListOf<SavedContact>()

            override suspend fun checkArchive(file: ByteArray) = assertEquals("file", String(file))

            override suspend fun restoreArchive(
                file: ByteArray,
                recoveryKey: String,
            ): RecoveredData {
                assertEquals("file", String(file))
                keys += recoveryKey
                if (recoveryKey != TEST_KEY) throw RequestException(RequestFailure.Rejected)
                return RecoveredData(emptyList(), emptyList(), null)
            }
        }
    private val picker =
        object : ActivityResultRegistry(), ActivityResultRegistryOwner {
            override val activityResultRegistry = this

            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(archive))
            }
        }
    private lateinit var model: InboxModel
    private lateinit var back: OnBackPressedDispatcher

    @OptIn(ExperimentalTestApi::class)
    private fun openFile() {
        val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
        shadowOf(resolver).registerInputStream(archive, "file".byteInputStream())
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val scope = rememberCoroutineScope()
            model = remember(scope) { InboxModel(engine, scope, authorizeDirectory = { true }) }
            val transfers = transferSlots(model, null, {}, platform, TransferHaptics(true) {})
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                Themed { RequestsHost(model, directory = true, transfers = transfers) }
            }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.directory.openManage() }
        compose.onNodeWithText(RESTORE).performClick()
        compose.waitUntilExactlyOneExists(hasSetTextAction() and hasText("Row 1"))
    }

    private fun row(number: Int) = compose.onNode(hasSetTextAction() and hasText("Row $number"))

    private val restore
        get() = compose.onNodeWithText("Restore data and create new identity")

    @Test
    fun aRejectedKeyStaysForACorrection() {
        openFile()
        row(1).performTextInput(WRONG_KEY)
        restore.performClick()
        compose
            .onNodeWithText("Could not process the archive.", substring = true)
            .assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        restore.assertIsEnabled()
        row(1).performTextReplacement(KEY_ROWS[0])
        restore.performClick()
        compose.runOnIdle {
            assertEquals(listOf(WRONG_KEY, TEST_KEY), keys)
            assertNull("The restore locks the session", model.book.value)
            assertEquals(InboxMessage.Restored, model.state.value.message)
        }
        row(1).assertDoesNotExist()
    }

    @Test
    fun backReturnsToTheToolsWithoutARestore() {
        openFile()
        row(1).performTextInput(TEST_KEY)
        compose.runOnIdle { back.onBackPressed() }
        row(1).assertDoesNotExist()
        compose.onNodeWithText("Manage devices and recovery").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(RequestRoute.Manage, model.route.value)
            assertEquals(emptyList<String>(), keys)
        }
    }
}
