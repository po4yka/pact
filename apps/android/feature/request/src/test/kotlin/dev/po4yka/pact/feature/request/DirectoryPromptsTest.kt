// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SHOTS = "src/test/screenshots"
private const val TITLE = "Contacts and requests are locked"
private const val BODY = "Unlock them to pair with your first contact or to open saved ones."
private const val UNLOCK = "Unlock contacts and requests"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class DirectoryPromptsTest {
    @get:Rule val compose = createComposeRule()

    private var allowed = true
    private var unlocks = 0
    private lateinit var model: InboxModel

    private fun host(directory: Boolean = true, dark: Boolean = false) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            model =
                remember(scope) {
                    InboxModel(Directory(), scope, authorizeDirectory = { allowed })
                }
            Themed(dark) { RequestsHost(model, directory = directory) }
        }
    }

    private fun locked(state: InboxState = InboxState(), dark: Boolean = false) {
        compose.setContent {
            Themed(dark) { LockedDirectory(state, { unlocks++ }, directory = true) }
        }
    }

    private fun empty(
        dark: Boolean = false,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            val model = remember(scope) { InboxModel(Directory(), scope) }
            val book = ContactBook(persistentListOf(), null, hasIdentity = true)
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Themed(dark) {
                    InboxScreen(
                        InboxState(),
                        "",
                        model.inboxActions(book, true, null),
                        directory = true,
                        durable = true,
                        saved = {
                            savedActions(
                                model,
                                book,
                                InboxState(),
                                SavedActions(true, true, null),
                                DirectoryFilter(),
                            )
                        },
                    )
                }
            }
        }
    }

    private fun capture(name: String) {
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("$SHOTS/$name.png")
    }

    @Test
    fun theLockedContacts() {
        host()
        compose.onNodeWithText("Contacts").assertIsDisplayed()
        compose.onNodeWithText(BODY).assertIsDisplayed()
        capture("locked")
    }

    @Test
    fun theLockedRequestsHaveTheSameScreen() {
        host(directory = false)
        compose.onNodeWithText("Requests").assertIsDisplayed()
        compose.onNodeWithText(TITLE).assertIsDisplayed()
        compose.onNodeWithText(BODY).assertIsDisplayed()
        compose.onNodeWithText(UNLOCK).performClick()
        compose.onNodeWithText(TITLE).assertDoesNotExist()
    }

    @Test
    fun aRefusedUnlockReplacesTheSentenceAndKeepsTheTitle() {
        allowed = false
        host()
        compose.onNodeWithText(UNLOCK).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText(TITLE).assertIsDisplayed()
        compose.onNodeWithText(BODY).assertDoesNotExist()
        compose
            .onNodeWithText("Confirm your identity to open them.")
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.LiveRegion,
                    LiveRegionMode.Polite,
                ),
            )
        capture("locked_refused")
    }

    @Test
    fun anUnknownOutcomeOffersTheHistory() {
        locked(InboxState(message = InboxMessage.StorageFailed, checkHistoryAfterUnlock = true))
        compose.onNodeWithText(UNLOCK).assertDoesNotExist()
        capture("locked_history")
        compose.onNodeWithText("Unlock and check history").performClick()
        assertEquals(1, unlocks)
    }

    @Test
    @Config(qualifiers = "ru-rRU-w390dp-h880dp-xxhdpi")
    fun theLockedContactsInRussian() {
        locked(dark = true)
        capture("locked_ru_dark")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w320dp-h640dp-xxhdpi", fontScale = 2f)
    fun withLargeTextTheButtonIsAboveTheSentence() {
        locked()
        val button = compose.onNodeWithText("Открыть контакты и запросы").getUnclippedBoundsInRoot()
        val sentence =
            compose.onNodeWithText("Откройте их", substring = true).getUnclippedBoundsInRoot()
        assertTrue(button.bottom < sentence.top)
        capture("locked_ru_large")
    }

    /** The navigation bar of the application takes 80 dp of the 360 dp. */
    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xxhdpi")
    fun aLowWindowShowsTheWholeButton() {
        host()
        assertTrue(compose.onNodeWithText(UNLOCK).getUnclippedBoundsInRoot().bottom < 280.dp)
        capture("locked_landscape")
    }

    @Test
    fun theDirectoryWithoutAContactHasOnePairButton() {
        empty()
        compose.onNodeWithText("No contacts yet").assertIsDisplayed()
        compose.onAllNodesWithText("Pair with a contact").assertCountEquals(1)
        compose
            .onNodeWithContentDescription("Request history", substring = true)
            .assertIsDisplayed()
        capture("contacts_empty")
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w390dp-h880dp-xxhdpi")
    fun theDirectoryWithoutAContactFromRightToLeft() {
        empty(dark = true, LayoutDirection.Rtl)
        val row = compose.onNodeWithContentDescription("سجل الطلبات").getUnclippedBoundsInRoot()
        assertTrue(row.right < 195.dp)
        capture("contacts_empty_rtl_dark")
    }
}
