// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.approval_exchange.AdmissionAction
import uniffi.approval_exchange.AdmissionRole
import uniffi.approval_exchange.AdmissionView
import uniffi.approval_exchange.QuorumRole
import uniffi.approval_exchange.QuorumScope

class ComparisonTest {
    @Test
    fun allHexDigitsKeepTheirPositionEvenWhenGroupsRepeat() {
        val groups = List(15) { "00abcdef" } + "fedcba00"
        val code = groups.joinToString(" ")
        assertEquals(groups, fingerprintGroups(code))
        assertEquals(code, fingerprintGroups(code).joinToString(" "))
    }

    @Test
    fun transfersDuringAdmissionKeepBothHalvesNeutral() {
        fun phase(action: AdmissionAction, code: String? = null): Int? {
            val view =
                AdmissionView(AdmissionRole.DEVICE, "", code, listOf(action), false, null, null)
            return ScreenState(Stage.ADMISSION, admission = view).comparisonPhase()
        }
        assertEquals(0, phase(AdmissionAction.READ_CARD))
        assertEquals(1, phase(AdmissionAction.CONFIRM_PEER, "00abcdef"))
        assertEquals(0, phase(AdmissionAction.READ_SETUP))
        assertEquals(2, phase(AdmissionAction.CONFIRM_LINK, "fedcba00"))
        assertNull(phase(AdmissionAction.VERIFY))
    }

    @Test
    fun onlyTheDisplayedCodeHighlightsADiscHalf() {
        assertEquals(0, ScreenState().comparisonPhase())
        assertEquals(0, ScreenState(Stage.OFFER).comparisonPhase())
        assertEquals(0, ScreenState(Stage.FIRST_MATCH).comparisonPhase())
        val first = ScreenState(Stage.FIRST_MATCH, details = "00abcdef")
        assertEquals(1, first.comparisonPhase())
        assertEquals(0, first.copy(busy = true).comparisonPhase())
        assertEquals(0, ScreenState(Stage.INTRODUCTION).comparisonPhase())
        assertEquals(2, ScreenState(Stage.SECOND_MATCH, details = "fedcba00").comparisonPhase())
        val trial = QuorumTrial(QuorumRole.COLLECTOR, QuorumScope.IDENTITY, false)
        fun phase(step: QuorumStep, code: String = "") =
            ScreenState(Stage.QUORUM, details = code, quorum = QuorumState(trial, step))
                .comparisonPhase()
        assertEquals(0, phase(QuorumStep.CARDS))
        assertEquals(1, phase(QuorumStep.FIRST_MATCH, "00abcdef"))
        assertEquals(0, phase(QuorumStep.INTRODUCTIONS))
        assertEquals(2, phase(QuorumStep.SECOND_MATCH, "fedcba00"))
        assertNull(ScreenState(Stage.PAIRED).comparisonPhase())
        assertNull(ScreenState(Stage.RESULT).comparisonPhase())
    }
}
