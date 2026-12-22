// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val SET_LOCK = "Set a screen lock"
private const val NO_CONTACT = "Pair with a contact in person to send and receive requests."
private const val RECORDED = "Screen recording is on"
private const val PRACTICE = "Practice only. This exercise sends no requests."

/** What the Requests destination of `MainActivity` shows (ADR-038, debug and trial builds). */
@RunWith(AndroidJUnit4::class)
class RequestsAreaTest {
    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val application: PactApplication = ApplicationProvider.getApplicationContext()
    private val fixture = TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT, contact = null)
    private var recording = false
    private var report: ((Boolean) -> Unit)? = null

    @Before
    fun install() {
        application.trial = fixture.holder
        application.captureWatcher = { _: Activity, _: () -> Unit, onRecording: (Boolean) -> Unit ->
            report = onRecording
            onRecording(recording)
            val stop: () -> Unit = {}
            stop
        }
    }

    private fun openRequests() {
        val requests = compose.onAllNodesWithText("Requests")
        compose.waitUntil(timeoutMillis = 5000) { requests.fetchSemanticsNodes().isNotEmpty() }
        requests.onFirst().performClick()
    }

    @Test
    fun aDeviceWithoutASecureLockShowsTheSetLockTextsAndOpensNoSession() {
        fixture.secure = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openRequests()
            compose.onNodeWithText(SET_LOCK).assertIsDisplayed()
            assertEquals(2, compose.onAllNodesWithText("Requests").fetchSemanticsNodes().size)
            compose.onNodeWithText("Contacts").performClick()
            compose.onNodeWithText(SET_LOCK).assertIsDisplayed()
            assertEquals(2, compose.onAllNodesWithText("Contacts").fetchSemanticsNodes().size)
            assertEquals(1, compose.onAllNodesWithText("Requests").fetchSemanticsNodes().size)
            assertEquals(0, compose.onAllNodes(hasText(NO_CONTACT)).fetchSemanticsNodes().size)
            assertEquals(0, fixture.opens)
        }
    }

    @Test
    fun anInvitationNeedsALockAndAnExplicitRetry() {
        fixture.secure = false
        val intent =
            Intent(application, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(
                    Uri.parse("content://example/test.pactinvite"),
                    "application/vnd.pact.invite",
                )
            }
        ActivityScenario.launch<MainActivity>(intent).use {
            compose
                .onNodeWithText("Set a screen lock, then open the shared item again.")
                .assertIsDisplayed()
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText(SET_LOCK).assertIsDisplayed()
            assertEquals(0, fixture.opens)
        }
    }

    @Test
    fun aDeviceWithASecureLockShowsTheInbox() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openRequests()
            compose.onNodeWithText(NO_CONTACT).assertIsDisplayed()
            assertEquals(0, compose.onAllNodes(hasText(SET_LOCK)).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun aLockThatTheUserSetsShowsTheInboxAtTheReturn() {
        fixture.secure = false
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openRequests()
            compose.onNodeWithText(SET_LOCK).assertIsDisplayed()
            scenario.moveToState(Lifecycle.State.CREATED)
            fixture.secure = true
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText(NO_CONTACT).assertIsDisplayed()
        }
    }

    @Test
    fun aRecordingThatEndedWhilePactWasAwayShowsTheInboxAtTheReturn() {
        recording = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openRequests()
            compose.onNodeWithText(RECORDED).assertIsDisplayed()
            compose.onNodeWithText(PRACTICE).assertDoesNotExist()
            compose.onAllNodesWithText("Contacts").onFirst().performClick()
            compose.onNodeWithText(RECORDED).assertIsDisplayed()
            openRequests()
            scenario.moveToState(Lifecycle.State.CREATED)
            recording = false
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithText(NO_CONTACT).assertIsDisplayed()
        }
    }
}
