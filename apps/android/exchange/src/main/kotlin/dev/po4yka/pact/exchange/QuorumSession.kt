// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import uniffi.approval_exchange.Exchange
import uniffi.approval_exchange.QuorumResult
import uniffi.approval_exchange.QuorumRole
import uniffi.approval_exchange.QuorumScope

internal data class QuorumTrial(
    val role: QuorumRole,
    val scope: QuorumScope,
    val commonCircle: Boolean,
) : Operation

internal enum class QuorumAction : Operation {
    READ_CARD,
    INTRODUCE,
    READ_INTRO,
    CONFIRM,
    VOTE,
    COLLECT,
    APPLY,
    SEND_VOTER,
    SEND_RELAY,
    FORWARD,
}

internal enum class QuorumStep {
    CARDS,
    FIRST_MATCH,
    INTRODUCTIONS,
    SECOND_MATCH,
    REVIEW,
    COLLECT,
    AWAIT,
    RESULT,
}

internal data class QuorumState(
    val trial: QuorumTrial,
    val step: QuorumStep,
    val count: Int = 0,
    val result: QuorumResult? = null,
    val destination: QuorumRole? = null,
)

internal class QuorumSession(
    private val core: Exchange,
    private val files: PrivateTransfer,
    private val text: (Int, String) -> String,
    private val publish: (ByteArray, () -> Unit) -> Unit,
) {
    fun start(trial: QuorumTrial): ScreenState {
        publish(core.quorumStart(trial.role, trial.scope, trial.commonCircle)) {}
        return ScreenState(Stage.QUORUM, quorum = QuorumState(trial, QuorumStep.CARDS))
    }

    fun advance(action: QuorumAction, previous: ScreenState): ScreenState {
        val state = checkNotNull(previous.quorum)
        fun show(next: QuorumState, details: String = previous.details) =
            ScreenState(Stage.QUORUM, details, quorum = next)
        fun roster(match: QuorumStep, read: (ByteArray) -> String?): ScreenState {
            val packet = files.receive() ?: return previous.copy(message = R.string.no_input)
            val code = read(packet)
            return if (code == null) show(state.copy(count = state.count + 1))
            else show(QuorumState(state.trial, match), code)
        }
        fun accept(read: (ByteArray) -> QuorumResult): ScreenState {
            val packet = files.receive() ?: return previous.copy(message = R.string.no_input)
            files.discardOutgoing()
            return show(QuorumState(state.trial, QuorumStep.RESULT, result = read(packet)))
        }
        fun send(to: QuorumRole): ScreenState {
            files.discardOutgoing()
            val packet = core.quorumSend(to)
            publish(packet) { core.quorumHandoff(packet) }
            return show(state.copy(destination = to))
        }
        return when (action) {
            QuorumAction.READ_CARD -> roster(QuorumStep.FIRST_MATCH, core::quorumCard)
            QuorumAction.INTRODUCE -> {
                files.discardOutgoing()
                publish(core.quorumIntroduce()) {}
                show(QuorumState(state.trial, QuorumStep.INTRODUCTIONS), "")
            }
            QuorumAction.READ_INTRO -> roster(QuorumStep.SECOND_MATCH, core::quorumIntro)
            QuorumAction.CONFIRM -> {
                files.discardOutgoing()
                val review = core.quorumConfirm()
                val terms =
                    when (review.scope) {
                        QuorumScope.IDENTITY -> R.string.quorum_review_identity
                        QuorumScope.RELATIONSHIP -> R.string.quorum_review_relationship
                    }
                show(QuorumState(state.trial, QuorumStep.REVIEW), text(terms, review.voter))
            }
            QuorumAction.VOTE -> {
                files.discardOutgoing()
                val packet = core.quorumVote()
                if (packet == null) show(state.copy(step = QuorumStep.COLLECT))
                else {
                    publish(packet) { core.quorumHandoff(packet) }
                    show(state.copy(step = QuorumStep.AWAIT))
                }
            }
            QuorumAction.COLLECT -> accept(core::quorumCollect)
            QuorumAction.APPLY -> accept(core::quorumApply)
            QuorumAction.SEND_VOTER -> send(QuorumRole.VOTER)
            QuorumAction.SEND_RELAY -> send(QuorumRole.RELAY)
            QuorumAction.FORWARD -> send(QuorumRole.READER)
        }
    }
}
