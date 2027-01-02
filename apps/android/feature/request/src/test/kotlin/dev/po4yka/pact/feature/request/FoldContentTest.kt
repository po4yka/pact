// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactWindow
import dev.po4yka.pact.core.designsystem.WindowFold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w840dp-h800dp-mdpi")
class FoldContentTest {
    @get:Rule val compose = createComposeRule()
    private val fold = mutableStateOf<WindowFold?>(WindowFold(true, 380.dp, 420.dp))

    @Test
    fun cameraMovesAcrossPosturesWithoutReopeningOrCrossingTheHinge() {
        var opens = 0
        var closes = 0
        compose.setContent {
            CodeLayout(
                fold.value,
                { size ->
                    DisposableEffect(Unit) {
                        opens++
                        onDispose { closes++ }
                    }
                    Box(size.testTag("media"))
                },
                Modifier.size(800.dp, 640.dp),
            ) { image ->
                Text("Controls")
                image()
            }
        }
        fun media() = compose.onNodeWithTag("media").fetchSemanticsNode().boundsInRoot
        fun controls() = compose.onNodeWithText("Controls").fetchSemanticsNode().boundsInRoot
        assertTrue(media().right <= 380 && controls().left >= 420)
        fold.value = WindowFold(false, 270.dp, 300.dp)
        assertTrue(media().bottom <= 270 && controls().top >= 300)
        assertEquals(media().width, media().height, 0.01f)
        fold.value = null
        assertTrue(controls().bottom <= media().top)
        assertEquals(1, opens)
        assertEquals(0, closes)
    }

    @Test
    fun codeRequiresOnePixelPerModuleIncludingTheQuietZone() {
        val width = mutableStateOf(184.dp)
        val matrix = QrMatrix(177, BooleanArray(177 * 177))
        compose.setContent { QrImage(matrix, Modifier.size(width.value)) }
        val warning = compose.onNodeWithText("Enlarge the window to see the full QR code.")
        warning.assertIsDisplayed()
        width.value = 185.dp
        warning.assertDoesNotExist()
    }

    @Test
    fun changingTheHingeRestartsTheApprovalDelay() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactWindow(fold.value) {
                Text(if (rememberInputReady(true)) "Ready" else "Wait")
            }
        }
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS + 100)
        compose.onNodeWithText("Ready").assertExists()
        compose.runOnUiThread {
            fold.value = WindowFold(false, 300.dp, 300.dp)
            Snapshot.sendApplyNotifications()
        }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Wait").assertExists()
        compose.mainClock.advanceTimeBy(INPUT_PROTECTION_MILLIS)
        compose.onNodeWithText("Ready").assertExists()
    }

    @Test
    fun directoryShowsDetailsOnlyWhenThereAreTwoUsablePanes() {
        compose.setContent {
            PactWindow(contentFold = fold.value) {
                Themed {
                    InboxScreen(
                        InboxState(),
                        "Phone",
                        InboxActions({}, {}, {}, {}, {}),
                        durable = true,
                        directory = true,
                        hasDevices = true,
                        saved = { split -> item { Text(if (split) "List" else "Cards") } },
                        detail = { item { Text("Details") } },
                    )
                }
            }
        }
        assertTrue(compose.onNodeWithText("List").fetchSemanticsNode().boundsInRoot.right <= 380)
        assertTrue(compose.onNodeWithText("Details").fetchSemanticsNode().boundsInRoot.left >= 420)
        fold.value = WindowFold(false, 300.dp, 310.dp)
        compose.onNodeWithText("Cards").assertIsDisplayed()
        compose.onNodeWithText("Details").assertDoesNotExist()
    }
}
