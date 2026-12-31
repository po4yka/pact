// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialExchange
import dev.po4yka.pact.core.ffi.generated.trial.TrialIntent
import java.util.concurrent.atomic.AtomicReference

/**
 * The FFI mutex serializes callers. A screen lock can arrive on the main thread while a caller
 * waits for the mutex or loads storage. Replace the window immediately and reject a late result.
 */
internal class ExchangeWindow<T : Any>(private val retire: (T) -> Unit) {
    private val current = AtomicReference(AtomicReference<T?>())

    fun ticket(): AtomicReference<T?> = current.get()

    fun requireCurrent(ticket: AtomicReference<T?>) {
        if (ticket !== current.get()) throw TrialException.Cancelled()
    }

    fun exchange(ticket: AtomicReference<T?>, create: () -> T): T {
        requireCurrent(ticket)
        ticket.get()?.let {
            return it
        }
        val made = create()
        ticket.set(made)
        if (ticket !== current.get()) {
            ticket.getAndSet(null)?.let(retire)
            throw TrialException.Cancelled()
        }
        return made
    }

    fun lock() {
        current.getAndSet(AtomicReference(null)).getAndSet(null)?.let(retire)
    }
}

internal fun <T> ExchangeWindow<TrialExchange>.guard(
    ticket: AtomicReference<TrialExchange?>,
    intent: TrialIntent?,
    create: () -> TrialExchange,
    block: (TrialExchange) -> T,
): T {
    val exchange = exchange(ticket, create)
    return try {
        block(exchange).also { requireCurrent(ticket) }
    } catch (error: TrialException) {
        val keep = intent != null && keepsExchange(intent, error)
        if (!keep && ticket.compareAndSet(exchange, null)) exchange.close()
        throw error
    } catch (error: IllegalStateException) {
        requireCurrent(ticket)
        throw error
    }
}

/**
 * True when the Rust core keeps the exchange open after [error] of a `request` call of [intent]
 * (`exchange.rs`). The core runs each other operation through `run`, and `run` closes the exchange
 * on each error. Only `Unavailable` for an intent that the trial path does not run returns before
 * `run`. A `Stale` error of `request` comes from inside `run`, so it closes the exchange.
 */
internal fun keepsExchange(intent: TrialIntent, error: TrialException): Boolean =
    intent == TrialIntent.CLAIM_CONFIRMATION && error is TrialException.Unavailable
