// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.SavedContact
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class NewContactTest {
    @get:Rule val compose = createComposeRule()

    private val polite =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    private fun devices(count: Int) =
        List(count) {
                SavedContact(byteArrayOf(it.toByte()), "Phone $it", "2abb36f$it ".repeat(8).trim())
            }
            .toImmutableList()

    private fun book(count: Int): ContactBook {
        val devices = devices(count)
        return ContactBook(devices, null, true, added = NewContact(devices.last().deviceId))
    }

    private fun capture(name: String, text: String, dark: Boolean = false) {
        val book = book(2)
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed(dark) { NewContactDirectory(book) } }
        compose.mainClock.advanceTimeBy(SETTLED)
        compose.onNodeWithText(text).assertIsDisplayed().assert(polite)
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun theNewContactInTheLightTheme() = capture("new_contact", "New contact")

    @Test fun theNewContactInTheDarkTheme() = capture("new_contact_dark", "New contact", true)

    @Test
    @Config(qualifiers = "ru-w390dp-h880dp-xxhdpi", fontScale = 2f)
    fun theNewContactInRussianAtLargeText() = capture("new_contact_ru_large", "Новый контакт")

    @Test
    fun theListScrollsToTheContactAndTheHighlightEndsButTheTextStays() {
        val book = book(9)
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { NewContactDirectory(book) } }
        compose.mainClock.advanceTimeBy(SETTLED)
        compose.onNodeWithText("New contact").assertIsDisplayed().assert(polite)
        assertTrue(book.added?.highlighted == true)

        compose.mainClock.advanceTimeBy(NewContact.HIGHLIGHT_MILLIS)
        assertFalse(book.added?.highlighted == true)
        compose
            .onNodeWithText("New contact")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun theContactHasNoSecondHighlightWhenTheListAppearsAgain() {
        val book = book(9)
        val shown = mutableStateOf(true)
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { if (shown.value) NewContactDirectory(book) } }
        compose.mainClock.advanceTimeBy(SETTLED)
        assertTrue(book.added?.highlighted == true)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { shown.value = false }
        compose.onNodeWithText("New contact").assertDoesNotExist()
        assertFalse(book.added?.highlighted == true)
        compose.runOnIdle { shown.value = true }
        compose.onNodeWithText("Paired devices").assertIsDisplayed()
        assertFalse(book.added?.highlighted == true)
    }

    @Test
    fun onlyOneUnknownContactIsNew() {
        val devices = devices(3)
        val ids = devices.map { it.deviceId }
        val added = NewContact.of(devices, ids.take(2).toSet())
        assertEquals(listOf(devices[2]), devices.filter { added?.marks(it) == true })
        assertNull(NewContact.of(devices, null))
        assertNull(NewContact.of(devices, ids.toSet()))
        assertNull(NewContact.of(devices, ids.take(1).toSet()))
    }

    @Test
    fun theHighlightIsNeutralAndKeepsTheContrast() {
        val schemes = mutableSetOf<ColorScheme>()
        compose.setContent {
            Themed { schemes += MaterialTheme.colorScheme }
            Themed(dark = true) { schemes += MaterialTheme.colorScheme }
        }
        compose.waitForIdle()
        assertEquals(2, schemes.size)
        for (scheme in schemes) {
            val fill = scheme.secondaryContainer
            val channels = listOf(fill.red, fill.green, fill.blue)
            assertTrue(channels.max() - channels.min() < NEUTRAL)
            for (text in listOf(scheme.onSurface, scheme.onSurfaceVariant, scheme.primary)) {
                val lighter = maxOf(text.luminance(), fill.luminance())
                val darker = minOf(text.luminance(), fill.luminance())
                assertTrue((lighter + 0.05f) / (darker + 0.05f) >= 4.5f)
            }
        }
    }

    private companion object {
        const val SETTLED = 500L
        const val NEUTRAL = 0.03f
    }
}

@Composable
private fun NewContactDirectory(book: ContactBook) {
    val scope = rememberCoroutineScope()
    val model = remember(scope) { InboxModel(Directory(), scope) }
    val list = rememberLazyListState()
    NewContactArrival(book, list)
    InboxScreen(
        InboxState(),
        "",
        model.inboxActions(book, true, null),
        directory = true,
        durable = true,
        unlocked = true,
        list = list,
    ) {
        savedActions(
            model,
            book,
            InboxState(),
            SavedActions(true, true, null),
            DirectoryFilter(),
        )
    }
}
