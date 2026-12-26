// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.po4yka.pact.core.ffi.ContactAccess
import dev.po4yka.pact.core.ffi.SavedContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val CODE = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"
private const val PAUSED = "Paused on this device"
private const val VERIFIED = "Verified in person"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h1700dp-xxhdpi")
class ContactCardTest {
    @get:Rule val compose = createComposeRule()

    private val verified =
        SavedContact(byteArrayOf(1), "Nino Beridze iPhone", CODE, introduced = false)
    private val remote =
        SavedContact(byteArrayOf(2), "Boris Ivanov", CODE, remote = "Telegram", localAlias = "Dad")

    private fun paused(rotation: Boolean) =
        SavedContact(
            byteArrayOf(3),
            "Test phone",
            CODE,
            introduced = false,
            access = if (rotation) ContactAccess.Ordinary else ContactAccess.Paused,
            rotationPending = rotation,
        )

    @Composable
    private fun Cards(filter: DirectoryFilter = DirectoryFilter()) {
        Surface {
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                SearchDevices(filter, false)
                listOf(verified, remote, paused(false)).forEach { device ->
                    val open = device.effectiveAccess != ContactAccess.Paused
                    ContactCard(
                        device,
                        null,
                        openRequests = if (open) ({}) else null,
                        trust =
                            if (open) null
                            else
                                ({
                                    DirectoryRow(
                                        R.string.book_history,
                                        R.drawable.request_trust,
                                        device.label,
                                    ) {}
                                }),
                    ) {
                        DirectoryRow(
                            R.string.directory_details,
                            R.drawable.request_info,
                            device.label,
                        ) {}
                    }
                }
            }
        }
    }

    private fun capture(name: String, dark: Boolean = false) {
        compose.setContent { Themed(dark = dark) { Cards() } }
        compose.onRoot().assertAccessible()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun theCardsInTheLightTheme() = capture("contact_cards")

    @Test fun theCardsInTheDarkTheme() = capture("contact_cards_dark", dark = true)

    @Test
    @Config(qualifiers = "ru-w390dp-h3400dp-xhdpi", fontScale = 2f)
    fun theCardsInRussianAtLargeText() = capture("contact_cards_ru_large")

    @Test
    fun aPauseKeepsTheStatusOfThePairing() {
        listOf(false, true).forEach { rotation ->
            assertEquals(ContactAccess.Paused, paused(rotation).effectiveAccess)
        }
        compose.setContent {
            Themed { ContactCard(paused(rotation = true), null, null, null) {} }
        }
        compose.onNodeWithText(VERIFIED).assertIsDisplayed()
        compose.onNodeWithText(PAUSED).assertIsDisplayed()
        compose
            .onNode(hasContentDescription("Open requests", substring = true))
            .assertDoesNotExist()
    }

    /** An old record has no origin. The card must not claim a check that Rust does not report. */
    @Test
    fun aContactWithoutAnOriginHasNoVerifiedStatus() {
        val unknown = SavedContact(byteArrayOf(4), "Phone", CODE)
        val introduced = SavedContact(byteArrayOf(5), "Tablet", CODE, introduced = true)
        compose.setContent {
            Themed {
                Column {
                    listOf(unknown, introduced).forEach { ContactCard(it, null, {}, null) {} }
                }
            }
        }
        compose.onAllNodesWithText(VERIFIED).assertCountEquals(0)
        compose.onAllNodesWithText("Introduced by a linked phone").assertCountEquals(1)
    }

    @Test
    fun theAccessMenuShowsItsChoiceAndOneActionClearsAll() {
        val filter = DirectoryFilter()
        compose.setContent { Themed { SearchDevices(filter, false) } }
        val menu =
            hasText("Access") and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList)
        compose.onNodeWithText("Clear search and filters").assertDoesNotExist()
        compose.onNode(menu and hasText("All contacts")).performClick()
        compose.onNodeWithText("Requests paused").performClick()
        compose.onNode(menu and hasText("Requests paused")).assertIsDisplayed()
        assertEquals(ContactAccess.Paused, filter.access)
        compose.onNodeWithText("Name or fingerprint").performTextInput("ab")
        assertTrue(filter.active)
        compose.onNodeWithText("Clear search and filters").performClick()
        compose.runOnIdle {
            assertFalse(filter.active)
            assertEquals(null, filter.access)
        }
        compose.onNode(menu and hasText("All contacts")).assertIsDisplayed()
    }
}
