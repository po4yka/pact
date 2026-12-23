// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.ArchiveOperations
import dev.po4yka.pact.core.ffi.PersistentRequests
import dev.po4yka.pact.core.ffi.PortableArchive
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A fake of a debug interface. A test overrides the calls that it expects. */
internal inline fun <reified T : Any> unexpected(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        error("Unexpected call: ${method.name}")
    } as T

private var screen: @Composable () -> Unit = {}

class RecreatedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Themed { screen() } }
    }
}

/** A system picker covers the app, and the user can rotate the phone before the picker returns. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class DirectoryRecreationTest {
    @get:Rule val overlays = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val directory = Directory()
    private var reads = 0
    private val model =
        InboxModel(
            object : PersistentRequests by directory {
                override suspend fun contacts() = directory.contacts().also { reads++ }
            },
            scope,
            authorizeDirectory = { true },
        )

    @After
    fun close() {
        scope.cancel()
        screen = {}
    }

    private var shown = model

    private fun show(directory: Boolean, model: InboxModel = this.model) {
        shown = model
        val platform =
            TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, RecreatedActivity::class.java)
        screen = {
            RequestsHost(
                model,
                directory = directory,
                transfers = transferSlots(model, null, {}, platform, TransferHaptics(true) {}),
            )
        }
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
    }

    @Test
    fun aNewActivityKeepsTheDirectoryAndItsOpenTools() {
        show(directory = true)
        val controller = Robolectric.buildActivity(RecreatedActivity::class.java).setup()
        compose.runOnIdle { model.unlock() }
        scrollTo("Manage devices and recovery")
        compose.onNodeWithText("Manage devices and recovery").performClick()
        scrollTo("Hide device and recovery tools")
        val book = model.book.value
        val before = reads
        controller.recreate()
        compose.waitForIdle()
        assertSame(book, model.book.value)
        assertEquals(before, reads)
        scrollTo("Hide device and recovery tools")
        compose.onNodeWithText("Hide device and recovery tools").assertIsDisplayed()
    }

    /** The low window keeps the row of the tools off the screen after the rotation. */
    @Test
    fun aRotationKeepsTheToolsThatItMovesOffTheScreen() {
        val engine =
            object :
                PersistentRequests by directory,
                ArchiveOperations by unexpected<ArchiveOperations>() {
                override suspend fun exportArchive(haptics: Boolean) = archive()
            }
        show(directory = true, InboxModel(engine, scope, authorizeDirectory = { true }))
        val controller = Robolectric.buildActivity(RecreatedActivity::class.java).setup()
        compose.runOnIdle { shown.unlock() }
        scrollTo("Manage devices and recovery")
        compose.onNodeWithText("Manage devices and recovery").performClick()
        scrollTo("Export encrypted archive")
        compose.onNodeWithText("Export encrypted archive").performClick()
        compose
            .onNode(
                hasAnyAncestor(isDialog()) and
                    hasText("Export encrypted archive") and
                    hasClickAction(),
            )
            .performClick()
        compose.waitForIdle()
        val picker = shadowOf(controller.get()).nextStartedActivityForResult
        compose.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        RuntimeEnvironment.setQualifiers("w880dp-h120dp-land")
        controller.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("Export encrypted archive").assertDoesNotExist()
        val result = Intent().setData(Uri.parse("content://missing/1"))
        compose.runOnIdle {
            controller
                .get()
                .activityResultRegistry
                .dispatchResult(picker.requestCode, Activity.RESULT_OK, result)
        }
        scrollTo("Export encrypted archive")
        val error = controller.get().getString(R.string.archive_failed)
        compose.waitUntil { compose.onAllNodes(hasText(error)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** The generated class has a constructor without a native handle, for tests. */
    private fun archive(): PortableArchive {
        val generated = "dev.po4yka.pact.core.ffi.generated.trial."
        val noHandle = Class.forName(generated + "NoHandle")
        val handle =
            Class.forName(generated + "TrialArchive")
                .getConstructor(noHandle)
                .newInstance(noHandle.getField("INSTANCE").get(null))
        return PortableArchive::class
            .java
            .declaredConstructors
            .first { it.parameterCount == 2 }
            .newInstance(byteArrayOf(1), handle) as PortableArchive
    }

    /** The provider does not exist, so the error shows that the new activity got the file. */
    @Test
    fun aFileThatThePickerReturnsToANewActivityIsRead() {
        show(directory = false)
        val controller = Robolectric.buildActivity(RecreatedActivity::class.java).setup()
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.select(directory.first) }
        scrollTo("Open a .pact file")
        compose.onNodeWithText("Open a .pact file").performClick()
        val picker = shadowOf(controller.get()).nextStartedActivityForResult
        controller.recreate()
        val result = Intent().setData(Uri.parse("content://missing/1"))
        compose.runOnIdle {
            controller
                .get()
                .activityResultRegistry
                .dispatchResult(picker.requestCode, Activity.RESULT_OK, result)
        }
        val error = controller.get().getString(R.string.transfer_error)
        compose.waitUntil { compose.onAllNodes(hasText(error)).fetchSemanticsNodes().isNotEmpty() }
    }
}
