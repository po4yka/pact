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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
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

private const val KEY = "9c41e07b5fd2a836b1704ec928f6d35a6e0d97c4f3b85a12d7a94c600e52b8f1"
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
        compose.runOnIdle { model.recoveryKey.value = KEY }
    }

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr, dark: Boolean = false) =
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Themed(dark) { RecoveryKeyScreen(KEY, {}) }
            }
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
            assertEquals(KEY, model.recoveryKey.value)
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
        compose.runOnIdle { model.recoveryKey.value = KEY }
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
        compose.runOnIdle { assertEquals(KEY, model.recoveryKey.value) }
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
            for (part in KEY.chunked(4)) assertFalse(state.contains(part))
            val clipboard =
                ApplicationProvider.getApplicationContext<Application>()
                    .getSystemService(ClipboardManager::class.java)
            assertFalse(clipboard.hasPrimaryClip())
        }
    }

    @Test
    fun aTapMarksOneRow() {
        show()
        val rows = compose.onAllNodes(isToggleable())
        rows.assertCountEquals(4)
        rows[1].performClick().assertIsOn()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key.png")
        rows[2].performClick().assertIsOn()
        rows[1].assertIsOff()
        rows[2].performClick().assertIsOff()
        rows[0].assert(hasText("Row 1") and hasText(FIRST_ROW))
    }

    @Test
    fun theKeyInTheDarkTheme() {
        show(dark = true)
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_dark.png")
    }

    @Test
    @Config(qualifiers = "ar-w390dp-h1000dp-xxhdpi")
    fun theKeyFromRightToLeft() {
        show(LayoutDirection.Rtl)
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_rtl.png")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h2000dp-xxhdpi", fontScale = 2f)
    fun theKeyWithLargeRussianText() {
        show()
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/recovery_key_ru_large.png")
    }
}
