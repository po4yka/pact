// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import uniffi.approval_exchange.AdmissionView
import uniffi.approval_exchange.ContactResult
import uniffi.approval_exchange.Exchange

internal sealed interface Operation

internal enum class Action : Operation {
    START,
    READ_OFFER,
    MATCH_OFFER,
    READ_INTRODUCTION,
    MATCH_INTRODUCTION,
    ASK,
    READ_REQUEST,
    APPROVE,
    DECLINE,
    READ_RESPONSE,
    RESEND,
    ROTATE,
    CHALLENGE,
    PROVE,
    ACCEPT_KEY,
    PROOF_COPIED,
}

internal enum class Stage {
    START,
    QUORUM,
    ADMISSION,
    OFFER,
    FIRST_MATCH,
    INTRODUCTION,
    SECOND_MATCH,
    PAIRED,
    REQUEST,
    REVIEW,
    RESPONSE,
    WAITING,
    RESPONSE_BLOCKED,
    REVIEW_CLOSED,
    RESULT,
}

internal enum class UpdateStep {
    OFFER,
    CHALLENGE,
    PROOF,
}

internal data class ScreenState(
    val stage: Stage = Stage.START,
    val details: String = "",
    val message: Int? = null,
    val busy: Boolean = false,
    val progress: String? = null,
    val deadline: Long? = null,
    val update: UpdateStep? = null,
    val quorum: QuorumState? = null,
    val admission: AdmissionView? = null,
    val result: ContactResult? = null,
) {
    override fun toString(): String = stage.name
}

internal class ExchangeSession(
    private val native: AndroidNative,
    private val files: PrivateTransfer,
) {
    @Volatile private var exchange: Exchange? = null

    @Synchronized
    fun retire() {
        native.retire()
        exchange?.lock()
    }

    val admission: Boolean
        get() = native.admission

    fun clear() {
        exchange?.close()
        try {
            files.clear()
        } finally {
            if (!admission) native.clearKeys()
        }
    }

    private fun publish(packet: ByteArray, checkHandoff: () -> Unit) {
        files.send(packet) { rename ->
            checkHandoff()
            synchronized(this) {
                native.prompts.requireActive()
                rename()
            }
        }
    }

    fun run(action: Operation, previous: ScreenState, report: (String) -> Unit): ScreenState {
        native.report = report
        native.prompts.requireActive()
        if (action.opensSession(previous)) {
            if (admission) files.clear() else clear()
            exchange = native.vault().use { Exchange(native, files.directory.toString(), it) }
        }
        val core = checkNotNull(exchange)
        native.prompts.requireActive()
        return when (action) {
            is AdmissionCommand -> {
                AdmissionSession(core, files, native::phase, ::publish).run(action, previous).also {
                    if (action == AdmissionCommand.Cancel) native.clearKeys()
                }
            }
            is Action -> contactCheck(core, action, previous)
            is QuorumTrial -> quorum(core).start(action)
            is QuorumAction -> quorum(core).advance(action, previous)
        }
    }

    private fun quorum(core: Exchange) =
        QuorumSession(core, files, { id, voter -> native.text(id, voter) }, ::publish)

    private fun contactCheck(core: Exchange, action: Action, previous: ScreenState): ScreenState {
        fun send(packet: ByteArray, next: Stage): ScreenState {
            publish(packet) {
                if (next == Stage.REQUEST || next == Stage.RESPONSE) core.handoff(packet)
            }
            return ScreenState(next)
        }
        fun update(packet: ByteArray, step: UpdateStep): ScreenState {
            publish(packet) { core.handoffUpdate(packet) }
            return previous.copy(update = step, message = null)
        }
        fun readUpdate(handle: (ByteArray) -> ScreenState): ScreenState {
            val packet = files.receive() ?: return previous.copy(message = R.string.no_input)
            files.discardOutgoing()
            return handle(packet)
        }
        fun receive(next: Stage, step: (ByteArray) -> String): ScreenState {
            val bytes = files.receive() ?: return previous.copy(message = R.string.no_input)
            return ScreenState(next, step(bytes))
        }
        val next =
            when (action) {
                Action.START -> send(core.offer(), Stage.OFFER)
                Action.READ_OFFER -> receive(Stage.FIRST_MATCH, core::compare)
                Action.MATCH_OFFER -> send(core.introduce(), Stage.INTRODUCTION)
                Action.READ_INTRODUCTION -> receive(Stage.SECOND_MATCH, core::inspect)
                Action.MATCH_INTRODUCTION -> {
                    core.pair()
                    ScreenState(Stage.PAIRED)
                }
                Action.ASK -> send(core.request(), Stage.REQUEST)
                Action.READ_REQUEST ->
                    receive(Stage.REVIEW) { native.text(R.string.request_review, core.review(it)) }
                Action.APPROVE,
                Action.DECLINE -> send(core.reply(action == Action.APPROVE), Stage.RESPONSE)
                Action.RESEND -> {
                    files.discardOutgoing()
                    send(core.resendReply(), Stage.RESPONSE)
                }
                Action.READ_RESPONSE -> {
                    val packet =
                        files.receive() ?: return previous.copy(message = R.string.no_input)
                    ScreenState(Stage.RESULT, result = core.accept(packet))
                }
                Action.ROTATE -> {
                    files.discardOutgoing()
                    update(core.rotateKey(), UpdateStep.OFFER)
                }
                Action.CHALLENGE ->
                    readUpdate { update(core.challengeKey(it), UpdateStep.CHALLENGE) }
                Action.PROVE -> readUpdate { update(core.proveKey(it), UpdateStep.PROOF) }
                Action.ACCEPT_KEY ->
                    readUpdate {
                        core.acceptKey(it)
                        val stage =
                            when (previous.stage) {
                                Stage.RESPONSE -> Stage.RESPONSE_BLOCKED
                                Stage.REVIEW -> Stage.REVIEW_CLOSED
                                else -> Stage.PAIRED
                            }
                        ScreenState(stage, message = R.string.accepted_key)
                    }
                Action.PROOF_COPIED -> {
                    check(previous.update == UpdateStep.PROOF)
                    files.discardOutgoing()
                    val stage = if (previous.stage == Stage.REQUEST) Stage.WAITING else Stage.PAIRED
                    ScreenState(
                        stage,
                        message = R.string.proof_copied,
                        deadline = previous.deadline,
                    )
                }
            }
        return if (
            next.deadline == null &&
                (next.stage == Stage.REVIEW ||
                    next.stage == Stage.REQUEST ||
                    next.stage == Stage.RESPONSE)
        )
            next.copy(deadline = core.deadlineSeconds().toLong())
        else next
    }
}
