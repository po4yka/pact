// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import uniffi.approval_exchange.AdmissionAction

internal enum class ComparisonPhase(val disc: Int, val title: Int) {
    READY(0, R.string.pairing_steps),
    TRANSFER(0, R.string.transfer_files),
    WORKING(0, R.string.working),
    MISSING(0, R.string.waiting_for_file),
    PAUSED(0, R.string.waiting_for_file),
    UNAVAILABLE(0, R.string.code_unavailable),
    FIRST(1, R.string.first_code),
    SECOND(2, R.string.second_code),
}

internal fun ScreenState.comparisonPhase(): ComparisonPhase? {
    if (update != null) return null
    val phase =
        when (stage) {
            Stage.START -> if (message == null) ComparisonPhase.READY else return null
            Stage.OFFER,
            Stage.INTRODUCTION -> ComparisonPhase.TRANSFER
            Stage.FIRST_MATCH -> ComparisonPhase.FIRST
            Stage.SECOND_MATCH -> ComparisonPhase.SECOND
            Stage.QUORUM ->
                when (quorum?.step) {
                    QuorumStep.CARDS,
                    QuorumStep.INTRODUCTIONS -> ComparisonPhase.TRANSFER
                    QuorumStep.FIRST_MATCH -> ComparisonPhase.FIRST
                    QuorumStep.SECOND_MATCH -> ComparisonPhase.SECOND
                    else -> return null
                }
            Stage.ADMISSION -> {
                val actions = admission?.actions ?: return null
                when {
                    AdmissionAction.READ_CARD in actions || AdmissionAction.READ_SETUP in actions ->
                        ComparisonPhase.TRANSFER
                    AdmissionAction.CONFIRM_PEER in actions -> ComparisonPhase.FIRST
                    AdmissionAction.CONFIRM_LINK in actions -> ComparisonPhase.SECOND
                    else -> return null
                }
            }
            else -> return null
        }
    if (busy) return ComparisonPhase.WORKING
    if (phase == ComparisonPhase.TRANSFER) {
        return if (message == R.string.no_input) ComparisonPhase.MISSING else phase
    }
    if (phase == ComparisonPhase.READY) return phase
    val code = if (stage == Stage.ADMISSION) admission?.fingerprint else details
    if (code.isNullOrBlank()) return ComparisonPhase.UNAVAILABLE
    return if (message == R.string.no_input) ComparisonPhase.PAUSED else phase
}
