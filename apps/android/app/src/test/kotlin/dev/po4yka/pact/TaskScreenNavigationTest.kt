// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.designsystem.PactTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TaskScreenNavigationTest {
    init {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager)
            .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun theNavigationBarHidesOnATaskScreenAndShowsOnTheInbox() = checkHiding()

    @Test
    @Config(qualifiers = "w840dp-h720dp")
    fun theNavigationRailHidesOnATaskScreenAndShowsOnTheInbox() = checkHiding()

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun closingPracticeReturnsToSettingsAndContinuationOpensTheChosenDestination() {
        compose.setContent {
            PactTheme {
                PactNavDisplay(
                    onLeaveVault = {},
                    requests = { Text("Live inbox") },
                    contacts = { Text("Locked contacts") },
                ) {
                    Text("Locked vault")
                }
            }
        }
        fun tap(text: String) {
            compose.onNodeWithText(text).performSemanticsAction(SemanticsActions.OnClick)
        }
        tap("Settings")
        tap("How Pact works")
        compose.onNodeWithText("Close").assertIsDisplayed()
        tap("Close")
        tap("Read a sample reply")
        tap("Finish practice")
        compose.onNodeWithText("How Pact works").assertIsDisplayed()
        if (TRIAL_AVAILABLE) {
            tap("Read a sample reply")
            tap("Request declined")
            tap("Open requests")
            compose.onNodeWithText("Live inbox").assertIsDisplayed()
            tap("Settings")
        }
        tap("Compare sample codes")
        tap("All rows match")
        tap(if (TRIAL_AVAILABLE) "Open contacts" else "Read a sample reply")
        if (!TRIAL_AVAILABLE) tap("Finish practice")
        if (TRIAL_AVAILABLE) {
            compose.onNodeWithText("Locked contacts").assertIsDisplayed()
            compose.onNodeWithText("Locked vault").assertDoesNotExist()
        } else {
            compose.onNodeWithText("Locked contacts").assertDoesNotExist()
            compose.onNodeWithText("How Pact works").assertIsDisplayed()
        }
    }

    private fun checkHiding() {
        val task = mutableStateOf(false)
        compose.setContent {
            PactTheme {
                PactNavDisplay(
                    onLeaveVault = {},
                    requests = { onTask ->
                        val showsTask by task
                        LaunchedEffect(showsTask) { onTask(showsTask) }
                        Text(if (showsTask) "Review screen" else "Inbox screen")
                    },
                ) {}
            }
        }
        compose.onNodeWithText(requestsTab).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Inbox screen").assertIsDisplayed()
        compose.onNodeWithText(contactsTab).assertIsDisplayed()
        compose.runOnIdle { task.value = true }
        compose.onNodeWithText("Review screen").assertIsDisplayed()
        compose.onNodeWithText(contactsTab).assertDoesNotExist()
        compose.runOnIdle { task.value = false }
        compose.onNodeWithText("Inbox screen").assertIsDisplayed()
        compose.onNodeWithText(contactsTab).assertIsDisplayed()
    }
}
