// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import java.util.concurrent.atomic.AtomicReference

/**
 * The FFI mutex serializes callers. A screen lock can arrive on the main thread while a caller
 * waits for the mutex or loads storage. Replace the window immediately and reject a late result.
 */
internal class ExchangeWindow<T : Any>(private val retire: (T) -> Unit) {
    private val current = AtomicReference(AtomicReference<T?>())

    fun ticket(): AtomicReference<T?> = current.get()

    fun exchange(ticket: AtomicReference<T?>, create: () -> T): T {
        if (ticket !== current.get()) throw TrialException.Cancelled()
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
