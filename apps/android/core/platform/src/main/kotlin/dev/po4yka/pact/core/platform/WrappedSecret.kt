// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.SecretItem

/**
 * One secret, encrypted by its Keystore key, as the file of the item stores it.
 *
 * The encoding is `version (1) | policy (1) | IV length (1) | IV | ciphertext and tag`. The format
 * is local to this adapter and is not part of the protocol. [associatedData] binds the ciphertext
 * to the version, the item, and the policy, so a file of a different item or policy does not
 * decrypt.
 */
internal class WrappedSecret(
    val policy: AccessPolicy,
    val iv: ByteArray,
    val ciphertext: ByteArray,
) {
    fun encode(): ByteArray =
        byteArrayOf(FORMAT_VERSION, policy.code(), iv.size.toByte()) + iv + ciphertext

    companion object {
        const val FORMAT_VERSION: Byte = 1
        const val GCM_IV_LENGTH: Int = 12
        const val GCM_TAG_BITS: Int = 128
        private const val HEADER_LENGTH = 3
        private const val TAG_LENGTH = GCM_TAG_BITS / 8

        /** The longest file that [decode] reads: the header, the IV, the tag, and 1 KiB. */
        const val MAX_ENCODED_LENGTH: Int = HEADER_LENGTH + GCM_IV_LENGTH + TAG_LENGTH + 1024

        /**
         * Decodes [bytes], or throws [PactErrorCategory.STORAGE_FAILURE] for each encoding that is
         * not exactly the one that [encode] writes.
         */
        fun decode(bytes: ByteArray): WrappedSecret {
            val lengthIsValid =
                bytes.size >= HEADER_LENGTH + GCM_IV_LENGTH + TAG_LENGTH + 1 &&
                    bytes.size <= MAX_ENCODED_LENGTH
            val policy =
                policyOf(bytes.getOrElse(1) { 0 })?.takeIf {
                    lengthIsValid && bytes[0] == FORMAT_VERSION && bytes[2].toInt() == GCM_IV_LENGTH
                } ?: throw storageFailure()
            val ivEnd = HEADER_LENGTH + GCM_IV_LENGTH
            return WrappedSecret(
                policy = policy,
                iv = bytes.copyOfRange(HEADER_LENGTH, ivEnd),
                ciphertext = bytes.copyOfRange(ivEnd, bytes.size),
            )
        }

        /** The AEAD associated data of [item] with [policy]. */
        fun associatedData(item: SecretItem, policy: AccessPolicy): ByteArray =
            "Pact/SecureStorage/1/${item.fileName()}/".encodeToByteArray() + policy.code()

        private fun policyOf(code: Byte): AccessPolicy? =
            AccessPolicy.entries.firstOrNull { it.code() == code }

        private fun storageFailure() = PactCoreException(PactErrorCategory.STORAGE_FAILURE)
    }
}

/** The fixed code of a policy in [WrappedSecret]. */
internal fun AccessPolicy.code(): Byte =
    when (this) {
        AccessPolicy.USER_PRESENCE -> 1
        AccessPolicy.CURRENT_BIOMETRY -> 2
        AccessPolicy.UNLOCKED_DEVICE -> 3
    }

/** The fixed name of the file and the Keystore alias of an item. */
internal fun SecretItem.fileName(): String =
    when (this) {
        SecretItem.VAULT_DEK_A -> "vault-dek"
        SecretItem.VAULT_DEK_B -> "vault-dek-b"
        SecretItem.RECIPIENT_SEED_A -> "recipient-seed-a"
        SecretItem.RECIPIENT_SEED_B -> "recipient-seed-b"
        SecretItem.STORAGE_PROBE -> "storage-probe"
        SecretItem.VAULT_ANCHOR_A -> "vault-anchor-a"
        SecretItem.VAULT_ANCHOR_B -> "vault-anchor-b"
    }
