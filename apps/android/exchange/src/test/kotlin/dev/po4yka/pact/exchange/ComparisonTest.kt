// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import uniffi.approval_exchange.AdmissionAction
import uniffi.approval_exchange.AdmissionRole
import uniffi.approval_exchange.AdmissionStep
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

    private fun admission(action: AdmissionAction, code: String? = null): ScreenState {
        val view =
            AdmissionView(
                AdmissionRole.DEVICE,
                AdmissionStep.DIRECT,
                null,
                null,
                code,
                listOf(action, AdmissionAction.RETRY),
                true,
                null,
                null,
            )
        return ScreenState(Stage.ADMISSION, admission = view)
    }

    private fun quorum(step: QuorumStep, code: String = ""): ScreenState {
        val trial = QuorumTrial(QuorumRole.COLLECTOR, QuorumScope.IDENTITY, false)
        return ScreenState(Stage.QUORUM, details = code, quorum = QuorumState(trial, step))
    }

    @Test
    fun transferAndRetryStayNeutralInEveryMode() {
        val transfers =
            listOf(
                ScreenState(Stage.OFFER),
                ScreenState(Stage.INTRODUCTION),
                quorum(QuorumStep.CARDS),
                quorum(QuorumStep.INTRODUCTIONS),
                admission(AdmissionAction.READ_CARD),
                admission(AdmissionAction.READ_SETUP),
            )
        for (screen in transfers) {
            assertEquals(ComparisonPhase.TRANSFER, screen.comparisonPhase())
            assertEquals(ComparisonPhase.WORKING, screen.copy(busy = true).comparisonPhase())
            assertEquals(
                ComparisonPhase.MISSING,
                screen.copy(message = R.string.no_input).comparisonPhase(),
            )
        }
        for (phase in
            ComparisonPhase.entries - setOf(ComparisonPhase.FIRST, ComparisonPhase.SECOND)) {
            assertEquals(0, phase.disc)
        }
    }

    @Test
    fun onlyAVisibleCodeHighlightsItsHalf() {
        val checks =
            listOf(
                ScreenState(Stage.FIRST_MATCH, "00abcdef") to ComparisonPhase.FIRST,
                ScreenState(Stage.SECOND_MATCH, "fedcba00") to ComparisonPhase.SECOND,
                quorum(QuorumStep.FIRST_MATCH, "00abcdef") to ComparisonPhase.FIRST,
                quorum(QuorumStep.SECOND_MATCH, "fedcba00") to ComparisonPhase.SECOND,
                admission(AdmissionAction.CONFIRM_PEER, "00abcdef") to ComparisonPhase.FIRST,
                admission(AdmissionAction.CONFIRM_LINK, "fedcba00") to ComparisonPhase.SECOND,
            )
        for ((screen, phase) in checks) {
            assertEquals(phase, screen.comparisonPhase())
            assertEquals(ComparisonPhase.WORKING, screen.copy(busy = true).comparisonPhase())
            assertEquals(
                ComparisonPhase.PAUSED,
                screen.copy(message = R.string.no_input).comparisonPhase(),
            )
        }
        assertEquals(1, ComparisonPhase.FIRST.disc)
        assertEquals(R.string.first_code, ComparisonPhase.FIRST.title)
        assertEquals(2, ComparisonPhase.SECOND.disc)
        assertEquals(R.string.second_code, ComparisonPhase.SECOND.title)
        for (screen in
            listOf(
                ScreenState(Stage.FIRST_MATCH),
                quorum(QuorumStep.SECOND_MATCH, " "),
                admission(AdmissionAction.CONFIRM_LINK),
            )) {
            assertEquals(ComparisonPhase.UNAVAILABLE, screen.comparisonPhase())
        }
    }

    @Test
    fun closedSessionsAndResultsDoNotShowAComparison() {
        assertEquals(ComparisonPhase.READY, ScreenState().comparisonPhase())
        assertEquals(ComparisonPhase.WORKING, ScreenState(busy = true).comparisonPhase())
        assertNull(ScreenState(message = R.string.rejected).comparisonPhase())
        for (screen in
            listOf(
                ScreenState(Stage.PAIRED),
                ScreenState(Stage.WAITING),
                ScreenState(Stage.RESULT),
                quorum(QuorumStep.RESULT),
                admission(AdmissionAction.VERIFY),
            )) {
            assertNull(screen.comparisonPhase())
            assertNull(screen.copy(busy = true).comparisonPhase())
        }
    }
}
