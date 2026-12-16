// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import dev.po4yka.pact.feature.request.SendKind
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The trial session over a background stay (ADR-038, debug and trial builds). */
@Suppress("TooManyFunctions")
class TrialSessionHolderTest {
    private val limit = TRIAL_BACKGROUND_IDLE_LIMIT.inWholeMilliseconds
    private val fixture = TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT).also { it.prepare() }

    private fun assertKept() {
        assertEquals(0, fixture.session.locks)
        assertTrue(fixture.model.state.value.hasContact)
        assertTrue(fixture.model.state.value.outgoing)
    }

    private fun assertEnded() {
        assertEquals(1, fixture.session.locks)
        assertFalse(fixture.model.state.value.hasContact)
        assertFalse(fixture.model.state.value.outgoing)
        assertNull(fixture.model.textToSend(SendKind.Request))
    }

    @Test
    fun theLimitIsFiveMinutes() {
        assertEquals(5.minutes, TRIAL_BACKGROUND_IDLE_LIMIT)
        assertEquals(5.minutes, trialBackgroundLimit())
    }

    @Test
    fun aBackgroundStayBelowTheLimitKeepsTheContactAndTheInboxState() {
        fixture.holder.enterBackground()
        fixture.advance(limit - 1)
        fixture.holder.enterForeground()
        assertKept()
        assertEquals(0, fixture.pendingTimers)
        fixture.advance(limit)
        assertKept()
    }

    @Test
    fun aReturnAtExactlyTheLimitEndsTheSession() {
        fixture.now = limit
        fixture.holder.enterBackground()
        fixture.now += limit
        fixture.holder.enterForeground()
        assertEnded()
    }

    @Test
    fun theSessionAccessAfterTheLimitEndsTheSessionBeforeAnyUseOfIt() {
        fixture.holder.enterBackground()
        fixture.now += limit + 1
        assertNotNull(fixture.holder.session())
        assertEnded()
    }

    @Test
    fun theTimerEndsTheSessionWhileTheProcessLivesInTheBackground() {
        fixture.holder.enterBackground()
        assertEquals(1, fixture.pendingTimers)
        fixture.advance(limit - 1)
        assertKept()
        fixture.advance(1)
        assertEnded()
        assertEquals(0, fixture.pendingTimers)
    }

    @Test
    fun anOpenPromptIsCancelledAtBackgroundEntryWhileTheSessionSurvives() {
        fixture.holder.enterBackground()
        assertEquals(1, fixture.retires)
        assertKept()
    }

    @Test
    fun aManualEndCancelsThePromptEndsTheSessionAndStopsTheTimer() {
        fixture.holder.enterBackground()
        fixture.retires = 0
        fixture.holder.end()
        assertEquals(1, fixture.retires)
        assertEnded()
        assertEquals(0, fixture.pendingTimers)
    }

    @Test
    fun aNewHolderAfterProcessDeathHasNoSession() {
        fixture.holder.enterBackground()
        val restarted = TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT, contact = null)
        assertEquals(0, restarted.opens)
        val model = checkNotNull(restarted.holder.session()).model
        model.refresh()
        assertEquals(1, restarted.opens)
        assertFalse(model.state.value.hasContact)
        assertFalse(model.state.value.outgoing)
        assertEquals(0, restarted.session.locks)
        assertEquals(0, restarted.pendingTimers)
    }

    @Test
    fun theLastStoppedActivityIsTheBackgroundEntry() {
        fixture.holder.activityStarted()
        fixture.holder.activityStopped()
        assertEquals(1, fixture.pendingTimers)
        assertEquals(1, fixture.retires)
        fixture.holder.activityStarted()
        assertEquals(0, fixture.pendingTimers)
        assertKept()
    }

    @Test
    fun aSecondStartedActivityKeepsTheProcessInTheForeground() {
        fixture.holder.activityStarted()
        fixture.holder.activityStarted()
        fixture.holder.activityStopped()
        assertEquals(0, fixture.pendingTimers)
        assertEquals(0, fixture.retires)
        fixture.holder.activityStopped()
        assertEquals(1, fixture.pendingTimers)
        assertEquals(1, fixture.retires)
    }

    @Test
    fun aRecordingInProgressEndsTheSessionAndBlocksTheUseOfIt() {
        val model = fixture.model
        fixture.holder.setRecording(true)
        assertEquals(1, fixture.session.locks)
        assertFalse(model.state.value.hasContact)
        assertNull(fixture.holder.session())
        fixture.holder.setRecording(false)
        assertNotNull(fixture.holder.session())
    }

    @Test
    fun aRecordingInProgressBlocksTheOpeningOfASession() {
        val blocked = TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT)
        blocked.holder.setRecording(true)
        assertNull(blocked.holder.session())
        assertEquals(0, blocked.opens)
    }

    @Test
    fun theScreenOffWatchRunsWhileTheSessionLivesAndStopsWithIt() {
        var watches = 0
        var stops = 0
        var offEvent: () -> Unit = {}
        val watched =
            TrialFixture(
                TRIAL_BACKGROUND_IDLE_LIMIT,
                watchScreenOff = { onOff ->
                    watches++
                    offEvent = onOff
                    val stop: () -> Unit = { stops++ }
                    stop
                },
            )
        assertEquals(0, watches)
        watched.prepare()
        assertEquals(1, watches)
        watched.holder.enterBackground()
        offEvent()
        assertEquals(1, watched.session.locks)
        assertEquals(1, stops)
        assertFalse(watched.model.state.value.hasContact)
    }

    @Test
    fun aDeviceWithoutASecureLockOpensNoSession() {
        val locked = TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT).also { it.secure = false }
        assertNull(locked.holder.session())
        assertEquals(0, locked.opens)
        assertFalse(locked.holder.isDeviceSecure())
    }

    @Test
    fun aDeviceThatLosesItsLockEndsTheSessionAndOpensANewOneAfterTheLockReturns() {
        fixture.secure = false
        assertNull(fixture.holder.session())
        assertEquals(1, fixture.session.locks)
        fixture.secure = true
        assertNotNull(fixture.holder.session())
        assertEquals(2, fixture.opens)
    }
}
