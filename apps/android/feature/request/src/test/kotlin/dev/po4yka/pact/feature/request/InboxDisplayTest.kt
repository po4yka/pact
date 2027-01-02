// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.view.View
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.PairingStage
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w390dp-h880dp-xxhdpi")
class InboxDisplayTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aNewMessageScrollsIntoView() {
        val state = mutableStateOf(InboxState(hasContact = true))
        val list = LazyListState()
        val actions = InboxActions({}, {}, {}, {}, {})
        compose.setContent {
            Themed {
                InboxScreen(
                    state.value,
                    "Phone",
                    actions,
                    durable = true,
                    list = list,
                    saved = { _ ->
                        items(40) { index -> Text("Row $index", Modifier.height(80.dp)) }
                    },
                )
            }
        }
        compose.runOnIdle { runBlocking { list.scrollToItem(30) } }
        compose.runOnIdle { state.value = state.value.copy(message = InboxMessage.PromptCancelled) }
        compose.runOnIdle { assertTrue(list.firstVisibleItemIndex == 0) }
        compose.onNodeWithText("Row 30").assertDoesNotExist()
        compose.runOnIdle { runBlocking { list.scrollToItem(30) } }
        compose.onNodeWithText("Row 30").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(action = state.value.action + 1) }
        compose.runOnIdle { assertTrue(list.firstVisibleItemIndex == 0) }
    }

    @Test
    fun theScreenStaysOnOnlyWhileTwoPhonesPair() {
        val state = mutableStateOf(PairingState(PairingStep.Start))
        val actions = PairingActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            Themed {
                PairingScreen(
                    state.value,
                    actions,
                    ::fakeQrMatrix,
                    PLACEHOLDER_SCANNER,
                    qrContext = EmptyCoroutineContext,
                )
            }
        }
        compose.runOnIdle { assertFalse(view.keepScreenOn) }
        state.value =
            PairingState(PairingStep.Show(pairingProgress(PairingStage.Offer)), part = "Offer|A1|0")
        compose.runOnIdle { assertTrue(view.keepScreenOn) }
        state.value = PairingState(PairingStep.Added(pairingProgress(PairingStage.Complete, false)))
        compose.runOnIdle { assertFalse(view.keepScreenOn) }
    }
}
