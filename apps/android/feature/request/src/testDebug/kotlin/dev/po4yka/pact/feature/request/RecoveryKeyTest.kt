// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.app.Application
import android.content.ClipboardManager
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

internal const val TEST_KEY = "9c41e07b5fd2a836b1704ec928f6d35a6e0d97c4f3b85a12d7a94c600e52b8f1"
private const val GROUP = 4
private const val FIRST_ROW = "9c41e07b5fd2a836"
private const val STORED = "I stored the key"
private const val QUESTION = "Did you store the recovery key?"
private const val MANAGE = "Manage devices and recovery"

/** The recovery key of a saved archive on its own screen. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1000dp-xxhdpi")
class RecoveryKeyTest {
    @get:Rule(order = 0) val overlays = GrantHideOverlayWindowsRule()
    @get:Rule(order = 1) val compose = createComposeRule()

    private val saved = SaveableStateRegistry(null) { true }
    private var task = false
    private lateinit var model: InboxModel
    private lateinit var back: OnBackPressedDispatcher
    private lateinit var view: View

    @Composable
    private fun Host(manage: (@Composable () -> Unit)?) {
        val scope = rememberCoroutineScope()
        model = remember(scope) { InboxModel(Directory(), scope, authorizeDirectory = { true }) }
        val platform = TransferPlatform(::fakeQrMatrix, PLACEHOLDER_SCANNER, Activity::class.java)
        RequestsHost(
            model,
            onTask = { task = it },
            directory = true,
            transfers =
                transferSlots(model, null, {}, platform, TransferHaptics(true) {}).let {
                    if (manage == null) it else it.withManage(manage)
                },
        )
    }

    private fun TransferSlots.withManage(content: @Composable () -> Unit) =
        TransferSlots(tools, { _, _ -> content() }, recoveryKey, resume, trust, send, revoke)

    private fun showHost(manage: (@Composable () -> Unit)? = null) {
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            view = LocalView.current
            CompositionLocalProvider(LocalSaveableStateRegistry provides saved) {
                Themed { Host(manage) }
            }
        }
        compose.runOnIdle { model.unlock() }
        compose.runOnIdle { model.recoveryKey.value = TEST_KEY }
    }

    @Test
    fun theKeyReplacesTheContactsAndTheTools() {
        showHost()
        compose.onNodeWithText(FIRST_ROW, substring = true).assertIsDisplayed()
        compose.onNodeWithText(MANAGE).assertDoesNotExist()
        compose.runOnIdle { assertTrue("The navigation bar is hidden", task) }
        compose.runOnIdle { model.directory.openManage() }
        compose.onNodeWithText(FIRST_ROW, substring = true).assertIsDisplayed()
        compose.runOnIdle { assertEquals(RequestRoute.Manage, model.route.value) }
    }

    @Test
    fun backAsksAndDoesNotCloseTheKey() {
        showHost()
        compose.runOnIdle { model.directory.openManage() }
        compose.runOnIdle { back.onBackPressed() }
        compose.onNodeWithText(QUESTION).assertIsDisplayed()
        val flags = checkNotNull(ShadowDialog.getLatestDialog().window).attributes.flags
        assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(QUESTION).assertDoesNotExist()
        compose.onNodeWithText(FIRST_ROW, substring = true).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(TEST_KEY, model.recoveryKey.value)
            assertEquals(RequestRoute.Manage, model.route.value)
        }
    }

    @Test
    fun theToolsKeepTheirStateBehindTheKey() {
        val tools = mutableSetOf<Any>()
        showHost(manage = { tools += retain { Any() } })
        compose.runOnIdle { model.recoveryKey.value = null }
        compose.runOnIdle { model.directory.openManage() }
        compose.runOnIdle { assertEquals(1, tools.size) }
        compose.runOnIdle { model.recoveryKey.value = TEST_KEY }
        compose.onNodeWithText(FIRST_ROW, substring = true).assertIsDisplayed()
        compose.runOnIdle { model.recoveryKey.value = null }
        compose.onNodeWithText(FIRST_ROW, substring = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, tools.size) }
    }

    @Test
    fun onlyTheConfirmationRemovesTheKey() {
        showHost()
        compose.runOnIdle { assertTrue(view.keepScreenOn) }
        compose.onNodeWithText(STORED).performClick()
        compose.runOnIdle { assertEquals(TEST_KEY, model.recoveryKey.value) }
        compose.onNode(hasText(STORED) and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle {
            assertNull(model.recoveryKey.value)
            assertFalse(view.keepScreenOn)
        }
        compose.onAllNodesWithText(FIRST_ROW, substring = true).assertCountEquals(0)
        compose.onNodeWithText(MANAGE).assertIsDisplayed()
    }

    @Test
    fun theKeyGoesToNoSavedStateAndNoClipboard() {
        showHost()
        val row = compose.onNodeWithText(FIRST_ROW, substring = true)
        row.performTouchInput { longClick() }
        row.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        compose.runOnIdle {
            val state = saved.performSave().toString()
            for (part in TEST_KEY.chunked(GROUP)) assertFalse(state.contains(part))
            val clipboard =
                ApplicationProvider.getApplicationContext<Application>()
                    .getSystemService(ClipboardManager::class.java)
            assertFalse(clipboard.hasPrimaryClip())
        }
    }
}
