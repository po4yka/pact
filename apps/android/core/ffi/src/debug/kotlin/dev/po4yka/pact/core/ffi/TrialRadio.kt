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
public class TrialRadio(private val key: String, file: ByteArray?) {
    public val service: UUID = trialCall { UUID.fromString(trialRadioService(key)) }
    private val outgoing = file != null
    private var data = if (file == null) byteArrayOf() else trialCall { trialRadioSeal(key, file) }
    private var total = 0u
    public var offset: Int = 0
        private set

    public val complete: Boolean
        get() = offset > 0 && offset == if (outgoing) data.size else total.toInt()

    public fun read(limit: Int): ByteArray = trialCall {
        check(outgoing && !complete)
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
