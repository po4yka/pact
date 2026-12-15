// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComparisonTest {
    @Test
    fun allHexDigitsKeepTheirPositionEvenWhenGroupsRepeat() {
        val groups = List(15) { "00abcdef" } + "fedcba00"
        val code = groups.joinToString(" ")
        assertEquals(groups, fingerprintGroups(code))
        assertEquals(code, fingerprintGroups(code).joinToString(" "))
    }

    @Test
    fun eachDiscHalfStaysVisibleDuringTransferAndComparisonOnly() {
        assertEquals(0, ScreenState().comparisonPhase())
        assertEquals(1, ScreenState(Stage.OFFER, busy = true).comparisonPhase())
        assertEquals(1, ScreenState(Stage.FIRST_MATCH).comparisonPhase())
        assertEquals(2, ScreenState(Stage.INTRODUCTION).comparisonPhase())
        assertEquals(2, ScreenState(Stage.SECOND_MATCH).comparisonPhase())
        assertNull(ScreenState(Stage.PAIRED).comparisonPhase())
        assertNull(ScreenState(Stage.RESULT).comparisonPhase())
    }
}
