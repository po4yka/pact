// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.trial.TrialException
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrDecoderInterface
import dev.po4yka.pact.core.ffi.generated.trial.TrialQrEncoderInterface

/**
 * The parts of the QR transport of `pact-trial` for one message. The class changes no exchange: it
 * only gives the text of the next part.
 */
internal class TrialQrParts<T>(private val encoder: T) : QrParts
    where T : TrialQrEncoderInterface, T : AutoCloseable {
    override val total: Int = encoder.total().toInt()

    @Suppress("SwallowedException")
    override fun next(): String =
        try {
            encoder.nextPart()
        } catch (error: TrialException) {
            throw RequestException(error.toRequestFailure())
        }

    override fun close() {
        encoder.close()
    }
}

/**
 * The reader of the QR transport of `pact-trial`. The core ignores a text that is not a part of
 * this kind (`Rejected`) and a part of another transfer or a part after the end (`Stale`). It keeps
 * its parts after both errors, except after a `Rejected` for a wrong message: then it drops all
 * parts, and [progress] shows it. The reader gives null for both. Each other error is a failure.
 */
internal class TrialQrReader<T>(private val decoder: T) : QrReader
    where T : TrialQrDecoderInterface, T : AutoCloseable {
    @Suppress("SwallowedException")
    override fun receive(text: String): QrProgress? =
        try {
            decoder.receive(text).toModel()
        } catch (_: TrialException.Rejected) {
            null
        } catch (_: TrialException.Stale) {
            null
        } catch (error: TrialException) {
            throw RequestException(error.toRequestFailure())
        }

    @Suppress("SwallowedException")
    override fun message(): ByteArray? =
        try {
            decoder.message()
        } catch (error: TrialException) {
            throw RequestException(error.toRequestFailure())
        }

    @Suppress("SwallowedException")
    override fun progress(): QrProgress =
        try {
            decoder.progress().toModel()
        } catch (error: TrialException) {
            throw RequestException(error.toRequestFailure())
        }

    @Suppress("SwallowedException")
    override fun reset() {
        try {
            decoder.reset()
        } catch (error: TrialException) {
            throw RequestException(error.toRequestFailure())
        }
    }

    override fun close() {
        decoder.close()
    }
}
