// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import kotlinx.collections.immutable.ImmutableList

/**
 * The Rust core of Pact, as the application sees it.
 *
 * Each protocol and trust decision is in the Rust core. A screen shows the immutable models that
 * this interface returns (docs/ARCHITECTURE.md §4.2, §15.5). Tests use a fake of this interface.
 */
public interface PactCore {
    /**
     * Returns the version of the core and the cryptographic profiles that it knows.
     *
     * @throws PactCoreException if the core rejects the call.
     */
    public suspend fun coreInfo(): CoreInfo

    /**
     * Checks that [storage] works with [policy], and returns the protection level that it reports
     * (docs/CRYPTOGRAPHY.md §4.2).
     *
     * The Rust core keeps a fixed value that is not secret under [SecretItem.STORAGE_PROBE], opens
     * it, compares it, and deletes it. With [AccessPolicy.USER_PRESENCE], the probe can show two
     * system prompts.
     *
     * @throws PactCoreException if the core or the storage rejects the call.
     */
    public suspend fun probeSecureStorage(
        storage: SecureStorage,
        policy: AccessPolicy,
    ): ProtectionLevel
}

/** The description of the Rust core. */
public data class CoreInfo(
    public val coreVersion: String,
    public val profiles: ImmutableList<CryptoProfile>,
)

/** The description of one cryptographic profile (docs/CRYPTOGRAPHY.md §3). */
public data class CryptoProfile(
    public val id: ProfileId,
    public val purpose: ProfilePurpose,
    public val status: ProfileStatus,
)

/**
 * The key of a cryptographic profile in the application: the name of the profile in the
 * specification, which is unique in the list of the core. It is the only data of a profile that a
 * navigation key contains (docs/PLATFORM-STACK.md §3.5). It is not a wire identifier.
 */
@JvmInline public value class ProfileId(public val value: String)

/** The task of a profile. */
public enum class ProfilePurpose {
    SIGNATURE,
    CAPSULE_ENCRYPTION,
    LOCAL_STORAGE_ENCRYPTION,
}

/** The status of a profile in this version of the core. */
public enum class ProfileStatus {
    /**
     * The specification describes the profile as a candidate. Its wire format is not frozen, and
     * the core does not implement it.
     */
    CANDIDATE,
    /** The core uses this profile. Its format is under review. */
    IMPLEMENTED_CANDIDATE,
}
