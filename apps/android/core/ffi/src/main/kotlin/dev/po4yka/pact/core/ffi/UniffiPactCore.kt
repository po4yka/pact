// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.CoreInfo as GeneratedCoreInfo
import dev.po4yka.pact.core.ffi.generated.InternalException
import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.ProfileDescriptor
import dev.po4yka.pact.core.ffi.generated.ProfilePurpose as GeneratedProfilePurpose
import dev.po4yka.pact.core.ffi.generated.ProfileStatus as GeneratedProfileStatus
import dev.po4yka.pact.core.ffi.generated.coreInfo as generatedCoreInfo
import dev.po4yka.pact.core.ffi.generated.probeSecureStorage as generatedProbeSecureStorage
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Returns the [PactCore] of the Rust core, with its calls on [dispatcher].
 *
 * The application gets the core through Hilt. This function is for code outside the Hilt graph, for
 * example the instrumented tests of `:core:platform`, as `RustPactCore()` is on iOS.
 */
public fun rustPactCore(dispatcher: CoroutineDispatcher): PactCore = UniffiPactCore(dispatcher)

/**
 * The [PactCore] that calls the Rust core through the generated UniFFI bindings.
 *
 * No other class of the application uses the generated package. Each mapping in this file is
 * exhaustive and has no `else` branch, so a changed binding is a compile error.
 */
internal class UniffiPactCore
@Inject
constructor(@param:FfiDispatcher private val dispatcher: CoroutineDispatcher) : PactCore {
    override suspend fun coreInfo(): CoreInfo =
        withContext(dispatcher) { callCore { generatedCoreInfo().toModel() } }

    /** The probe blocks its thread, also during a system prompt, so it runs on [dispatcher]. */
    override suspend fun probeSecureStorage(
        storage: SecureStorage,
        policy: AccessPolicy,
    ): ProtectionLevel =
        withContext(dispatcher) {
            callCore {
                generatedProbeSecureStorage(SecureStorageBridge(storage), policy.toGenerated())
                    .toModel()
            }
        }
}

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

internal fun GeneratedCoreInfo.toModel(): CoreInfo =
    CoreInfo(
        coreVersion = coreVersion,
        profiles = profiles.map(ProfileDescriptor::toModel).toImmutableList(),
    )

internal fun ProfileDescriptor.toModel(): CryptoProfile =
    CryptoProfile(id = ProfileId(name), purpose = purpose.toModel(), status = status.toModel())

internal fun GeneratedProfilePurpose.toModel(): ProfilePurpose =
    when (this) {
        GeneratedProfilePurpose.SIGNATURE -> ProfilePurpose.SIGNATURE
        GeneratedProfilePurpose.CAPSULE_ENCRYPTION -> ProfilePurpose.CAPSULE_ENCRYPTION
        GeneratedProfilePurpose.LOCAL_STORAGE_ENCRYPTION -> ProfilePurpose.LOCAL_STORAGE_ENCRYPTION
    }

internal fun GeneratedProfileStatus.toModel(): ProfileStatus =
    when (this) {
        GeneratedProfileStatus.IMPLEMENTED_CANDIDATE -> ProfileStatus.IMPLEMENTED_CANDIDATE
        GeneratedProfileStatus.CANDIDATE -> ProfileStatus.CANDIDATE
    }
