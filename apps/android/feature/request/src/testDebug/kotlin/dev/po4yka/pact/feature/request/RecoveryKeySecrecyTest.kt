// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Application
import android.content.ClipboardManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.autofill.toAutofillValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PART = 4

/** The name of an object can contain a random hash, and a hash can contain a part of the key. */
private val OBJECT_ADDRESS = Regex("(@|0x)[0-9a-f]+")

/** The hidden rows give the recovery key to no other part of the system. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1000dp-xxhdpi")
class RecoveryKeySecrecyTest {
    @get:Rule val compose = createComposeRule()

    private val saved = SaveableStateRegistry(null) { true }

    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalSaveableStateRegistry provides saved) {
            Themed { RestoreScreen(DeviceNameDraft(PairingSession("Pixel")), {}) {} }
        }
    }

    private fun row(number: Int) = compose.onNode(hasSetTextAction() and hasText("Row $number"))

    @Test
    fun theKeyGoesToNoAccessibilityTextAndNoSavedState() {
        show()
        row(1).performTextInput(KEY_ROWS[0] + KEY_ROWS[1] + "6e0d9g")
        compose
            .onAllNodesWithContentDescription("16 of 16 characters", useUnmergedTree = true)
            .assertCountEquals(2)
        val nodes = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode().tree()
        val fills = nodes.mapNotNull { it.config.getOrNull(SemanticsProperties.FillableData) }
        val texts =
            (nodes.flatMap { node -> node.config.map { "${it.key.name}: ${it.value}" } } +
                    fills.map { "autofill: ${it.toAutofillValue()?.textValue}" })
                .map { it.replace(OBJECT_ADDRESS, "") }
        val state = saved.performSave().toString().replace(OBJECT_ADDRESS, "")
        assertTrue(texts.any { it.startsWith("autofill: \u2022") })
        for (part in KEY_ROWS.take(2).flatMap { it.chunked(PART) } + "6e0d") {
            assertEquals(emptyList<String>(), texts.filter { it.contains(part) })
            assertFalse(state.contains(part))
        }
    }

    @Test
    fun theKeyIsSensitiveAndDoesNotGoToTheClipboard() {
        show()
        row(1).performTextInput(KEY_ROWS[0])
        row(1).assert(SemanticsMatcher.expectValue(SemanticsProperties.IsSensitiveData, true))
        row(1).performTextInputSelection(TextRange(0, KEY_ROWS[0].length))
        row(1).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        row(1).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.X) } }
        compose.runOnIdle {
            val clipboard =
                ApplicationProvider.getApplicationContext<Application>()
                    .getSystemService(ClipboardManager::class.java)
            assertFalse(clipboard.hasPrimaryClip())
        }
        compose.onNodeWithText("16 of 64 characters.", substring = true).assertExists()
    }

    private fun SemanticsNode.tree(): List<SemanticsNode> =
        listOf(this) + children.flatMap { it.tree() }
}
