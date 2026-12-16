// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import kotlin.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** A release build ends the trial session at each background entry. */
class ReleaseTrialPolicyTest {
    @Test
    fun theReleasePolicyEndsTheSessionAtBackgroundEntry() {
        assertEquals(Duration.ZERO, trialBackgroundLimit())
        val fixture = TrialFixture(trialBackgroundLimit())
        fixture.prepare()
        fixture.holder.enterBackground()
        assertEquals(1, fixture.session.locks)
        assertFalse(fixture.model.state.value.hasContact)
        assertEquals(0, fixture.pendingTimers)
    }
}
