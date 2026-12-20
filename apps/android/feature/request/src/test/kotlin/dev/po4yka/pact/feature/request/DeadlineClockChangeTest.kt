// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.po4yka.pact.core.ffi.Freshness
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** The paused clock of the test draws some frames in this time, not a minute. */
private const val FRAMES_MILLIS = 100L

/** A clock that a test sets. */
private class SetClock(var now: Instant, private val zone: ZoneId = ZoneId.of("UTC")) : Clock() {
    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = SetClock(now, zone)

    override fun instant(): Instant = now
}

/**
 * The deadline text reads the clock again at once when the user sets the clock or the time zone of
 * the device, and does not wait for the next minute.
 */
@RunWith(AndroidJUnit4::class)
class DeadlineClockChangeTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val overlays = GrantHideOverlayWindowsRule()

    @Test fun expiryRemovesBothDecisions() = expire(DecisionState.Reviewing)

    @Test fun expiryClosesAnOpenConfirmationWithoutSigning() = expire(DecisionState.Confirming)

    private fun expire(state: DecisionState) {
        val clock = SetClock(NOW)
        val review = model()
        val current = mutableStateOf(state)
        var closed = 0
        val actions =
            NO_ACTIONS.copy(
                select = { error("Unexpected selection") },
                confirm = { error("Unexpected signature") },
                close = { closed++ },
                expire = { current.value = DecisionState.Expired },
            )
        compose.setContent {
            CompositionLocalProvider(LocalReviewClock provides clock) {
                RequestScreen(review, current.value, actions)
            }
        }
        if (state == DecisionState.Confirming) compose.onNode(isDialog()).assertExists()
        clock.now = review.request.expiresAt
        sendSystemBroadcast(Intent.ACTION_TIME_CHANGED)
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("The request expired").assertExists()
        compose.onNodeWithText("Answer the contact check").assertDoesNotExist()
        compose.onNodeWithText("Decline request").assertDoesNotExist()
        clock.now = NOW
        sendSystemBroadcast(Intent.ACTION_TIME_CHANGED)
        compose.onNodeWithText("Close the request").performClick()
        assertEquals(1, closed)
    }

    private fun sendSystemBroadcast(action: String) {
        ApplicationProvider.getApplicationContext<Context>().sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeBy(FRAMES_MILLIS)
        compose.waitForIdle()
    }

    private fun deadlineTextNow(): String =
        compose
            .onNodeWithText("Answer by", substring = true)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .joinToString()

    @Test
    fun theMinutesChangeAtOnceWhenTheDeviceClockChanges() {
        val start = Instant.parse("2026-12-18T10:00:00Z")
        val deadline = start.plus(Duration.ofSeconds(10 * 60 + 30))
        val clock = SetClock(start)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalReviewClock provides clock) {
                Text(deadlineText(Freshness.Interactive, deadline, rememberMinuteNow(deadline)))
            }
        }
        compose.onNodeWithText("The request ends in 10 minutes").assertExists()

        clock.now = start.plus(Duration.ofMinutes(5))
        sendSystemBroadcast(Intent.ACTION_TIME_CHANGED)

        compose.onNodeWithText("The request ends in 5 minutes").assertExists()
    }

    @Test
    fun theDeferredTimeChangesAtOnceWhenTheTimeZoneChanges() {
        val saved = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val deadline = Instant.now().plus(Duration.ofDays(2))
            compose.mainClock.autoAdvance = false
            compose.setContent {
                Text(deadlineText(Freshness.Deferred, deadline, rememberMinuteNow(deadline)))
            }
            val inUtc = deadlineTextNow()

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tbilisi"))
            sendSystemBroadcast(Intent.ACTION_TIMEZONE_CHANGED)

            assertNotEquals(inUtc, deadlineTextNow())
        } finally {
            TimeZone.setDefault(saved)
        }
    }
}
