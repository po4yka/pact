// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.vault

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

    @Test
    fun aBackPressInTheCompactLayoutReturnsToTheOverview() {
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
        compose.onNodeWithText("Incoming requests").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Recipient key generation 2").assertExists()
        compose.runOnUiThread { systemBack.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("Recipient key generation 2").assertDoesNotExist()
        compose.onNodeWithText("Incoming requests").assertExists()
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
        compose.onNodeWithText("Incoming requests").assertExists()
        compose.runOnIdle { state.value = VaultUiState(status = null) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("Incoming requests").assertDoesNotExist()
    }
}
