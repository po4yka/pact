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
        val restarted = TrialFixture(TRIAL_BACKGROUND_IDLE_LIMIT)
        restarted.session.contact = null
        restarted.model.refresh()
        assertFalse(restarted.model.state.value.hasContact)
        assertFalse(restarted.model.state.value.outgoing)
        assertEquals(0, restarted.session.locks)
    }
}
