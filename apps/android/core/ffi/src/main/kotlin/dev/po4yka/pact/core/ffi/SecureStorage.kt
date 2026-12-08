// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

/** A secret that the platform secure storage keeps. The adapter maps each item to a fixed name. */
public enum class SecretItem {
    /** The vault DEK. */
    VAULT_DEK_A,
    /** The item of the storage probe. It holds a fixed value that is not secret. */
    STORAGE_PROBE,
    /** The second vault DEK slot. */
    VAULT_DEK_B,
    /** The first X-Wing recipient seed slot. */
    RECIPIENT_SEED_A,
    /** The second X-Wing recipient seed slot. */
    RECIPIENT_SEED_B,
    /** The vault rollback anchor of an odd manifest version. It is not secret. */
    VAULT_ANCHOR_A,
    /** The vault rollback anchor of an even manifest version. */
    VAULT_ANCHOR_B;

    /**
     * The exact length of the value of this item. The Rust core sets the same length, and a device
     * test compares the two ([rustSecretItemLengths]).
     */
    public val byteCount: Int
        get() =
            when (this) {
                VAULT_DEK_A,
                STORAGE_PROBE,
                VAULT_DEK_B,
                RECIPIENT_SEED_A,
                RECIPIENT_SEED_B -> SecureStorage.ITEM_BYTES
                VAULT_ANCHOR_A,
                VAULT_ANCHOR_B -> SecureStorage.ANCHOR_BYTES
            }
}

/**
 * The access policy of an item (docs/ARCHITECTURE.md §14.3).
 *
 * Each policy also binds the item to this device, needs a secure lock screen, and needs an unlocked
 * device.
 */
public enum class AccessPolicy {
    /** Each use needs a strong biometric or the device credential. */
    USER_PRESENCE,
    /**
     * Each use needs a strong biometric of the current enrolled set. The adapters reject it as an
     * unsupported capability.
     */
    CURRENT_BIOMETRY,
    /**
     * Each use needs only an unlocked device; no prompt shows. The vault rollback anchor uses it.
     */
    UNLOCKED_DEVICE,
}

/**
 * Where the platform keeps the protection of an item, as the adapter reports it. It is not verified
 * hardware attestation.
 */
public enum class ProtectionLevel {
    /** An Android Keystore key in a StrongBox secure element. */
    STRONG_BOX,
    /** An Android Keystore key in the trusted execution environment. */
    TRUSTED_ENVIRONMENT,
    /** An item of the iOS data protection Keychain. */
    KEYCHAIN,
    /** A key that only software protects. The core rejects it. */
    SOFTWARE,
}

/**
 * The native secure storage that the Rust core calls (docs/ARCHITECTURE.md §15.2,
 * `PlatformSecureStorage`).
 *
 * The core calls each method synchronously from a background thread. A method can show a system
 * prompt and block that thread until the user answers. Each failure throws [PactCoreException]: an
 * adapter does not fall back to weaker protection (INVARIANTS.md, invariant 3). An adapter does not
 * log the secret.
 */
public interface SecureStorage {
    public companion object {
        /** The length of a DEK, a recipient seed, and the probe value. */
        public const val ITEM_BYTES: Int = 32

        /** The length of a vault rollback anchor. */
        public const val ANCHOR_BYTES: Int = 72
    }

    /** Checks slot metadata without authenticating or reading the secret. */
    public fun contains(item: SecretItem): Boolean

    /**
     * Borrows [secret] for this call and keeps it as [item] with [policy], and returns the
     * protection level. An item that exists is not replaced: the call throws
     * [PactErrorCategory.STORAGE_FAILURE].
     */
    public fun protect(item: SecretItem, policy: AccessPolicy, secret: ByteArray): ProtectionLevel

    /**
     * Opens [item] with [policy]. The caller owns and clears the returned array. Returns `null` if
     * the item does not exist. A stored policy that is not [policy] throws
     * [PactErrorCategory.STORAGE_FAILURE].
     */
    public fun open(item: SecretItem, policy: AccessPolicy): ByteArray?

    /** Deletes [item]. The delete of a missing item succeeds. */
    public fun delete(item: SecretItem)
}
