// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A release build has no trial session, so Examples and Codes open only the exercises. */
@RunWith(AndroidJUnit4::class)
class ReleaseRequestsAreaTest {
    @get:Rule val hideOverlayWindows = GrantHideOverlayWindowsRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val application: Application = ApplicationProvider.getApplicationContext()

    private fun openRequests() {
        val requests = compose.onAllNodesWithText("Examples")
        compose.waitUntil(timeoutMillis = 5000) { requests.fetchSemanticsNodes().isNotEmpty() }
        requests.onFirst().performClick()
    }

    private fun assertPracticeOnly(secure: Boolean) {
        application.setDeviceSecure(secure)
        ActivityScenario.launch(MainActivity::class.java).use {
            openRequests()
            compose
                .onNodeWithText("Practice only. This exercise sends no requests.")
                .assertIsDisplayed()
            assertEquals(
                0,
                compose.onAllNodes(hasText("Set a screen lock")).fetchSemanticsNodes().size,
            )
            compose.onNodeWithText("Codes").performClick()
            compose.onNodeWithText("Sample codes").assertIsDisplayed()
            compose.onNodeWithText("Settings").performClick()
            compose.onNodeWithText("If you lose your phone").performScrollTo().performClick()
            compose
                .onNodeWithText("This phone runs in local mode.", substring = true)
                .performScrollTo()
                .assertIsDisplayed()
            compose.onNodeWithText("Open Contacts").assertDoesNotExist()
        }
    }

    @Test
    fun releaseDoesNotInstallTrialTransfers() {
        val intent =
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "pact1:AQ")
        assertNull(trialInput(intent))
        val fixture = TrialFixture(trialBackgroundLimit())
        assertNull(
            trialTransfers(fixture.model, null, { error("Consumed input") }, false) {
                error("Changed haptics")
            },
        )
    }

    @Test
    fun previewOffersNoSigningOrPairingAndClosesInTheBackground() {
        application.setDeviceSecure(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openRequests()
            compose.onNodeWithText("Preview a payment request").performClick()
            compose.onNodeWithText("Local preview only.", substring = true).assertIsDisplayed()
            assertEquals(
                0,
                compose.onAllNodes(hasText("Sign payment question")).fetchSemanticsNodes().size,
            )
            assertEquals(
                0,
                compose.onAllNodes(hasText("Pair with a contact")).fetchSemanticsNodes().size,
            )
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            compose.onNodeWithText("Preview a payment request").assertIsDisplayed()
        }
    }

    @Test fun aDeviceWithoutASecureLockStillShowsThePractice() = assertPracticeOnly(secure = false)

    @Test fun aDeviceWithASecureLockShowsThePractice() = assertPracticeOnly(secure = true)
}
