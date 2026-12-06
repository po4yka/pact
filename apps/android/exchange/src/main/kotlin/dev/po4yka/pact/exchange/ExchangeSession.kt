// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import uniffi.approval_exchange.Exchange

internal enum class Action {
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
}

internal enum class Stage {
    START,
    OFFER,
    FIRST_MATCH,
    INTRODUCTION,
    SECOND_MATCH,
    PAIRED,
    REQUEST,
    REVIEW,
    RESPONSE,
    RESULT,
}

internal data class ScreenState(
    val stage: Stage = Stage.START,
    val details: String = "",
    val message: Int? = null,
    val busy: Boolean = false,
    val deadline: Long? = null,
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

    fun clear() {
        exchange?.close()
        try {
            files.clear()
        } finally {
            native.clear()
        }
    }

    fun run(action: Action, previous: ScreenState): ScreenState {
        native.prompts.requireActive()
        if (action == Action.START) {
            clear()
            exchange = Exchange(native, files.directory.toString())
        }
        val core = checkNotNull(exchange)
        native.prompts.requireActive()
        fun send(packet: ByteArray, next: Stage): ScreenState {
            files.send(packet) { publish ->
                if (next == Stage.REQUEST || next == Stage.RESPONSE) core.handoff(packet)
                synchronized(this) {
                    native.prompts.requireActive()
                    publish()
                }
            }
            return ScreenState(next)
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
                Action.READ_REQUEST -> receive(Stage.REVIEW, core::review)
                Action.APPROVE,
                Action.DECLINE -> send(core.reply(action == Action.APPROVE), Stage.RESPONSE)
                Action.READ_RESPONSE -> receive(Stage.RESULT, core::accept)
            }
        return if (next.stage == Stage.REVIEW || next.stage == Stage.REQUEST)
            next.copy(deadline = core.deadlineSeconds().toLong())
        else next
    }
}
