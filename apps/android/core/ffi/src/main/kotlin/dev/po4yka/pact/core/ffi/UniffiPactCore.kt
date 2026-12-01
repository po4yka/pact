// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.AccessPolicy as GeneratedAccessPolicy
import dev.po4yka.pact.core.ffi.generated.CoreInfo as GeneratedCoreInfo
import dev.po4yka.pact.core.ffi.generated.InternalException
import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.ProfileDescriptor
import dev.po4yka.pact.core.ffi.generated.ProfilePurpose as GeneratedProfilePurpose
import dev.po4yka.pact.core.ffi.generated.ProfileStatus as GeneratedProfileStatus
import dev.po4yka.pact.core.ffi.generated.ProtectionLevel as GeneratedProtectionLevel
import dev.po4yka.pact.core.ffi.generated.SecretItem as GeneratedSecretItem
import dev.po4yka.pact.core.ffi.generated.SecureStorageProvider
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
 * The generated provider interface over a hand-written [SecureStorage].
 *
 * The Rust core calls it. It maps each [PactCoreException] to the generated [PactException], so the
 * core gets the typed category. A different exception reaches UniFFI, which reports it to the core
 * as an internal failure.
 */
internal class SecureStorageBridge(private val storage: SecureStorage) : SecureStorageProvider {
    override fun protectItem(
        item: GeneratedSecretItem,
        policy: GeneratedAccessPolicy,
        secret: ByteArray,
    ): GeneratedProtectionLevel =
        try {
            bridged { storage.protect(item.toModel(), policy.toModel(), secret).toGenerated() }
        } finally {
            // This array is the copy of the secret that the bindings gave to Kotlin. The bridge
            // owns it, so it clears it. The copies of UniFFI and JNA are not cleared.
            secret.fill(0)
        }

    override fun openItem(item: GeneratedSecretItem, policy: GeneratedAccessPolicy): ByteArray? =
        bridged {
            storage.open(item.toModel(), policy.toModel())
        }

    override fun deleteItem(item: GeneratedSecretItem): Unit = bridged {
        storage.delete(item.toModel())
    }
}

internal inline fun <T> bridged(call: () -> T): T =
    try {
        call()
    } catch (exception: PactCoreException) {
        throw exception.category.toGenerated()
    }

internal fun PactErrorCategory.toGenerated(): PactException =
    when (this) {
        PactErrorCategory.UNSUPPORTED_CAPABILITY -> PactException.UnsupportedCapability()
        PactErrorCategory.LOCKED -> PactException.Locked()
        PactErrorCategory.CANCELLED -> PactException.Cancelled()
        PactErrorCategory.INVALID_EVIDENCE -> PactException.InvalidEvidence()
        PactErrorCategory.STALE_STATE -> PactException.StaleState()
        PactErrorCategory.STORAGE_FAILURE -> PactException.StorageFailure()
        PactErrorCategory.MALFORMED_INPUT -> PactException.MalformedInput()
        PactErrorCategory.INTERNAL_FAILURE -> PactException.InternalFailure()
    }

internal fun GeneratedSecretItem.toModel(): SecretItem =
    when (this) {
        GeneratedSecretItem.VAULT_DEK -> SecretItem.VAULT_DEK
        GeneratedSecretItem.STORAGE_PROBE -> SecretItem.STORAGE_PROBE
    }

internal fun GeneratedAccessPolicy.toModel(): AccessPolicy =
    when (this) {
        GeneratedAccessPolicy.USER_PRESENCE -> AccessPolicy.USER_PRESENCE
        GeneratedAccessPolicy.CURRENT_BIOMETRY -> AccessPolicy.CURRENT_BIOMETRY
    }

internal fun AccessPolicy.toGenerated(): GeneratedAccessPolicy =
    when (this) {
        AccessPolicy.USER_PRESENCE -> GeneratedAccessPolicy.USER_PRESENCE
        AccessPolicy.CURRENT_BIOMETRY -> GeneratedAccessPolicy.CURRENT_BIOMETRY
    }

internal fun GeneratedProtectionLevel.toModel(): ProtectionLevel =
    when (this) {
        GeneratedProtectionLevel.STRONG_BOX -> ProtectionLevel.STRONG_BOX
        GeneratedProtectionLevel.TRUSTED_ENVIRONMENT -> ProtectionLevel.TRUSTED_ENVIRONMENT
        GeneratedProtectionLevel.KEYCHAIN -> ProtectionLevel.KEYCHAIN
        GeneratedProtectionLevel.SOFTWARE -> ProtectionLevel.SOFTWARE
    }

internal fun ProtectionLevel.toGenerated(): GeneratedProtectionLevel =
    when (this) {
        ProtectionLevel.STRONG_BOX -> GeneratedProtectionLevel.STRONG_BOX
        ProtectionLevel.TRUSTED_ENVIRONMENT -> GeneratedProtectionLevel.TRUSTED_ENVIRONMENT
        ProtectionLevel.KEYCHAIN -> GeneratedProtectionLevel.KEYCHAIN
        ProtectionLevel.SOFTWARE -> GeneratedProtectionLevel.SOFTWARE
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
        GeneratedProfileStatus.CANDIDATE -> ProfileStatus.CANDIDATE
    }
