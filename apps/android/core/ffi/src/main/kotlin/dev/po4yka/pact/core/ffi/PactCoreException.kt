// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.InternalException
import dev.po4yka.pact.core.ffi.generated.PactException
import kotlin.coroutines.cancellation.CancellationException

/** The typed error categories of the core (docs/ARCHITECTURE.md §15.6). */
public enum class PactErrorCategory {
    UNSUPPORTED_CAPABILITY,
    LOCKED,
    CANCELLED,
    INVALID_EVIDENCE,
    STALE_STATE,
    STORAGE_FAILURE,
    MALFORMED_INPUT,
    INTERNAL_FAILURE,
    /** The commit succeeded, but a later step failed. The next open shows the current state. */
    OUTCOME_UNKNOWN,
}

/**
 * The core rejected a call.
 *
 * The exception has a category and no other data, so a log of it cannot contain request data. It is
 * always a rejection: no caller reacts to it with a weaker operation (INVARIANTS.md, invariant 3).
 */
public class PactCoreException(public val category: PactErrorCategory) : Exception(category.name)

/**
 * Runs one call into the Rust core and maps each exception of the bindings to a
 * [PactCoreException].
 *
 * The bindings throw [PactException] for the typed error of the call. They throw
 * [InternalException] or a different [RuntimeException] for a failure outside the typed error, for
 * example a panic in the core or a value that the bindings cannot decode. Each of these is an
 * internal failure, never a success. A cancellation of the coroutine is not an error of the core
 * and passes through.
 *
 * An [Error] is not caught. If the native library does not load, or its checksums do not agree with
 * the bindings, the process stops. This is the safe termination that docs/ARCHITECTURE.md §15.6
 * permits.
 *
 * The [PactCoreException] does not keep the caught exception as its cause. An exception of the
 * bindings can contain a message from the core, and [PactCoreException] has only a category, so
 * that a log of it cannot contain request data.
 */
// The caught exception is not the cause of the new exception, on purpose: see the comment above.
@Suppress("detekt:SwallowedException")
internal inline fun <T> callCore(call: () -> T): T =
    try {
        call()
    } catch (exception: PactException) {
        throw PactCoreException(exception.toCategory())
    } catch (exception: CancellationException) {
        throw exception
    } catch (_: InternalException) {
        throw PactCoreException(PactErrorCategory.INTERNAL_FAILURE)
    } catch (_: RuntimeException) {
        throw PactCoreException(PactErrorCategory.INTERNAL_FAILURE)
    }

internal fun PactException.toCategory(): PactErrorCategory =
    when (this) {
        is PactException.UnsupportedCapability -> PactErrorCategory.UNSUPPORTED_CAPABILITY
        is PactException.Locked -> PactErrorCategory.LOCKED
        is PactException.Cancelled -> PactErrorCategory.CANCELLED
        is PactException.InvalidEvidence -> PactErrorCategory.INVALID_EVIDENCE
        is PactException.StaleState -> PactErrorCategory.STALE_STATE
        is PactException.StorageFailure -> PactErrorCategory.STORAGE_FAILURE
        is PactException.MalformedInput -> PactErrorCategory.MALFORMED_INPUT
        is PactException.InternalFailure -> PactErrorCategory.INTERNAL_FAILURE
        is PactException.OutcomeUnknown -> PactErrorCategory.OUTCOME_UNKNOWN
    }
