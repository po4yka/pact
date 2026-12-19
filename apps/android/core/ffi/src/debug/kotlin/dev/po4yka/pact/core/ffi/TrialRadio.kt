// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.trialRadioAppend
import dev.po4yka.pact.core.ffi.generated.trial.trialRadioFrame
import dev.po4yka.pact.core.ffi.generated.trial.trialRadioKey
import dev.po4yka.pact.core.ffi.generated.trial.trialRadioOpen
import dev.po4yka.pact.core.ffi.generated.trial.trialRadioSeal
import dev.po4yka.pact.core.ffi.generated.trial.trialRadioService
import java.util.UUID

/** A single QR-bound packet. The Rust codec rejects gaps, oversized and mixed transfers. */
public class TrialRadio(private val key: String, private val prepare: (suspend () -> ByteArray)?) {
    public val service: UUID = trialCall { UUID.fromString(trialRadioService(key)) }
    private val outgoing = prepare != null
    private var data = byteArrayOf()
    private var total = 0u
    public var offset: Int = 0
        private set

    public val complete: Boolean
        get() = offset > 0 && offset == if (outgoing) data.size else total.toInt()

    /** Checks delivery at the first read and returns one frame from the same sealed packet. */
    public suspend fun read(limit: Int): ByteArray = trialCall {
        check(outgoing && !complete)
        if (offset == 0) data = trialRadioSeal(key, checkNotNull(prepare).invoke())
        trialRadioFrame(data, offset.toUInt(), limit.toUInt()).also { offset += it.size - HEADER }
    }

    public fun write(frame: ByteArray): Unit = trialCall {
        check(!outgoing && !complete)
        val progress = trialRadioAppend(data, frame, total)
        data = progress.partial
        total = progress.total
        offset = data.size
    }

    public fun finish(): ByteArray = trialCall {
        check(complete)
        if (outgoing) byteArrayOf() else trialRadioOpen(key, data)
    }

    public companion object {
        private const val HEADER = 8

        public fun newKey(): String = trialCall { trialRadioKey() }
    }
}
