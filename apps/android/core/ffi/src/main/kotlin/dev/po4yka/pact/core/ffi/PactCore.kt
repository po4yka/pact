// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import kotlinx.collections.immutable.ImmutableList

/**
 * The Rust core of Pact, as the application sees it.
 *
 * Each protocol and trust decision is in the Rust core. A screen shows the immutable models that
 * this interface returns (docs/ARCHITECTURE.md §4.2, §15.5). Tests use a fake of this interface.
 */
interface PactCore {
    /**
     * Returns the version of the core and the cryptographic profiles that it knows.
     *
     * @throws PactCoreException if the core rejects the call.
     */
    suspend fun coreInfo(): CoreInfo
}

/** The description of the Rust core. */
data class CoreInfo(val coreVersion: String, val profiles: ImmutableList<CryptoProfile>)

/** The description of one cryptographic profile (docs/CRYPTOGRAPHY.md §3). */
data class CryptoProfile(
    val id: ProfileId,
    val purpose: ProfilePurpose,
    val status: ProfileStatus,
)

/**
 * The key of a cryptographic profile in the application: the name of the profile in the
 * specification, which is unique in the list of the core. It is the only data of a profile that a
 * navigation key contains (docs/PLATFORM-STACK.md §3.5). It is not a wire identifier.
 */
@JvmInline value class ProfileId(val value: String)

/** The task of a profile. */
enum class ProfilePurpose {
    SIGNATURE,
    CAPSULE_ENCRYPTION,
    LOCAL_STORAGE_ENCRYPTION,
}

/** The status of a profile in this version of the core. */
enum class ProfileStatus {
    /**
     * The specification describes the profile as a candidate. Its wire format is not frozen, and
     * the core does not implement it.
     */
    CANDIDATE
}
