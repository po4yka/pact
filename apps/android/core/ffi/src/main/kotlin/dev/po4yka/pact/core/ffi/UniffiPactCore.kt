// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.CoreInfo as GeneratedCoreInfo
import dev.po4yka.pact.core.ffi.generated.ProfileDescriptor
import dev.po4yka.pact.core.ffi.generated.ProfilePurpose as GeneratedProfilePurpose
import dev.po4yka.pact.core.ffi.generated.ProfileStatus as GeneratedProfileStatus
import dev.po4yka.pact.core.ffi.generated.coreInfo as generatedCoreInfo
import dev.po4yka.pact.core.ffi.generated.probeSecureStorage as generatedProbeSecureStorage
import javax.inject.Inject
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

internal const val SLOT_LIBRARY = "pact_ffi"
