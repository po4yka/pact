// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadlineTest {
    @Test
    fun displayOnlyCountsWholeMinutesAboveTheLastMinute() {
        assertEquals(2L, remainingMinutes(300, 180))
        assertEquals(1L, remainingMinutes(300, 240))
        assertEquals(0L, remainingMinutes(300, 241))
        assertEquals(0L, remainingMinutes(300, 299))
        assertEquals(-1L, remainingMinutes(300, 300))
    }

    @Test
    fun aDecisionCannotUseTheTimeOfTheLastScreenRefresh() {
        assertTrue(beforeDeadline(300, 299))
        assertFalse(beforeDeadline(300, 300))
        assertFalse(beforeDeadline(300, 301))
        assertFalse(beforeDeadline(300, -1))
    }
}
