// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import dev.po4yka.pact.core.ffi.VaultStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h780dp")
class VaultMotionTest {
    @get:Rule val compose = createComposeRule()
    private val current = VaultStatus(4uL, "Personal", 2uL, 1uL)

    private fun openIncomingRequests(): OnBackPressedDispatcher {
        lateinit var systemBack: OnBackPressedDispatcher
        compose.setContent {
            val view = LocalView.current
            SideEffect {
                systemBack =
                    checkNotNull(view.findViewTreeOnBackPressedDispatcherOwner())
                        .onBackPressedDispatcher
            }
            PactTheme {
                VaultContent(VaultUiState(status = current), null, {}, {}) {
                    VaultSettings(it, null, null, VaultActions({}, {}, {}, {}))
                }
            }
        }
        compose.onNodeWithText("Recipient key generation 2").assertDoesNotExist()
        compose
            .onNodeWithText("Key for incoming requests")
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Recipient key generation 2").assertExists()
        compose.onNodeWithText("Stored data").assertDoesNotExist()
        return systemBack
    }

    private fun backEvent(progress: Float) =
        BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)

    @Test
    fun aBackPressInTheCompactLayoutReturnsToTheOverview() {
        val systemBack = openIncomingRequests()
        compose.runOnUiThread { systemBack.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Recipient key generation 2").assertDoesNotExist()
        compose.onNodeWithText("Stored data").assertExists()
    }

    @Test
    fun aCancelledBackGestureKeepsTheDetail() {
        val systemBack = openIncomingRequests()
        for (progress in listOf(0.25f, 0.5f, 0.9f)) {
            compose.runOnUiThread {
                systemBack.dispatchOnBackStarted(backEvent(0f))
                systemBack.dispatchOnBackProgressed(backEvent(progress))
            }
            compose.waitForIdle()
            compose.onNodeWithText("Stored data").assertExists()
            compose.runOnUiThread { systemBack.dispatchOnBackCancelled() }
            compose.waitForIdle()
            compose.onNodeWithText("Recipient key generation 2").assertExists()
            compose.onNodeWithText("Stored data").assertDoesNotExist()
        }
    }

    @Test
    fun aCompletedBackGestureReturnsToTheOverview() {
        val systemBack = openIncomingRequests()
        compose.runOnUiThread {
            systemBack.dispatchOnBackStarted(backEvent(0f))
            systemBack.dispatchOnBackProgressed(backEvent(0.8f))
            systemBack.onBackPressed()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Recipient key generation 2").assertDoesNotExist()
        compose.onNodeWithText("Stored data").assertExists()
    }

    @Test
    fun lockingRemovesTheOverviewInTheSameFrame() {
        val state = mutableStateOf(VaultUiState(status = current))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PactTheme {
                VaultContent(state.value, null, {}, {}) {
                    VaultSettings(it, null, null, VaultActions({}, {}, {}, {}))
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Key for incoming requests").assertExists()
        compose.runOnIdle { state.value = VaultUiState(status = null) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Key for incoming requests").assertDoesNotExist()
    }
}
