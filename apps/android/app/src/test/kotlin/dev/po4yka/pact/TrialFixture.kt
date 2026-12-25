// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact

import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.OperationId
import dev.po4yka.pact.core.ffi.PairingChoice
import dev.po4yka.pact.core.ffi.PairingProgress
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.QrKind
import dev.po4yka.pact.core.ffi.QrParts
import dev.po4yka.pact.core.ffi.QrReader
import dev.po4yka.pact.core.ffi.RequestException
import dev.po4yka.pact.core.ffi.RequestFailure
import dev.po4yka.pact.core.ffi.RequestSession
import dev.po4yka.pact.core.ffi.ResponseResult
import dev.po4yka.pact.core.ffi.SignedAnswer
import dev.po4yka.pact.feature.request.InboxModel
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/** A request session that starts with [contact] until [lock]. It counts the calls of [lock]. */
internal class FakeTrialSession(var contact: String? = "device") : RequestSession {
    var locks = 0

    override suspend fun contact(): String? = contact

    override suspend fun request(): ByteArray = byteArrayOf(1, 2, 3)

    override suspend fun review(capsule: ByteArray): PreparedRequest =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun accept(reply: ByteArray): ResponseResult =
        throw RequestException(RequestFailure.Unavailable)

    override var deviceName = "Test phone"

    override fun normalizedDeviceName(name: String): String? = name.trim().ifEmpty { null }

    override suspend fun currentPairing(): PairingProgress? = null

    override suspend fun startPairing(choice: PairingChoice): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun joinPairing(choice: PairingChoice, packet: ByteArray): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun receivePairing(packet: ByteArray): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun confirmPairing(): PairingProgress =
        throw RequestException(RequestFailure.Unavailable)

    override suspend fun closePairing() = Unit

    override fun qrParts(kind: QrKind, bytes: ByteArray): QrParts =
        throw RequestException(RequestFailure.Unavailable)

    override fun qrReader(kind: QrKind): QrReader =
        throw RequestException(RequestFailure.Unavailable)

    override fun lock() {
        locks++
        contact = null
    }

    override suspend fun decide(
        operationId: OperationId,
        decision: Decision,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer = throw DecisionException(DecisionFailure.Unavailable)
}

/**
 * A trial session holder with a fake session, a controlled clock, and a timer that the test runs.
 * [prepare] gives the inbox a contact and an outgoing request.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class TrialFixture(
    limit: Duration,
    contact: String? = "device",
    watchScreenOff: (() -> Unit) -> () -> Unit = { {} },
) {
    val session = FakeTrialSession(contact)
    var now = 0L
    var retires = 0
    var opens = 0

    /** Whether the fake device has a secure screen lock. */
    var secure = true
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private val cancelled = mutableSetOf<Int>()
    val scope = CoroutineScope(UnconfinedTestDispatcher())
    val holder =
        TrialSessionHolder(
            limit = limit,
            clock = { now },
            schedule = { delay, task ->
                val index = timers.size
                timers += (now + delay) to task
                { cancelled += index }
            },
            open = {
                opens++
                TrialSession(InboxModel(session, scope)) { retires++ }
            },
            watchScreenOff = watchScreenOff,
            deviceSecure = { secure },
        )

    val model: InboxModel
        get() = checkNotNull(holder.session()).model

    /** The number of timers that were set and not cancelled. */
    val pendingTimers: Int
        get() = timers.indices.count { it !in cancelled }

    fun prepare() {
        model.refresh()
        model.sendContactCheck()
    }

    /** Moves the clock and runs each timer that is due and not cancelled. */
    fun advance(millis: Long) {
        now += millis
        timers.withIndex().toList().forEach { (index, timer) ->
            if (index !in cancelled && timer.first <= now) {
                cancelled += index
                timer.second()
            }
        }
    }
}
