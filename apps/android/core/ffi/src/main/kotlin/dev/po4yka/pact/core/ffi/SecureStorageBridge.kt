// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import dev.po4yka.pact.core.ffi.generated.AccessPolicy as GeneratedAccessPolicy
import dev.po4yka.pact.core.ffi.generated.PactException
import dev.po4yka.pact.core.ffi.generated.ProtectionLevel as GeneratedProtectionLevel
import dev.po4yka.pact.core.ffi.generated.SecretItem as GeneratedSecretItem
import dev.po4yka.pact.core.ffi.generated.SecureStorageProvider
import dev.po4yka.pact.core.ffi.generated.secretItemLengths
import java.util.concurrent.CancellationException

/**
 * The exact length of the value of each item, as the Rust core gives it. [SecretItem.byteCount]
 * keeps a copy, because the JVM unit tests cannot load the Rust library. A device test compares the
 * two. The call blocks its thread.
 */
public fun rustSecretItemLengths(): Map<SecretItem, Int> = callCore {
    secretItemLengths().associate { it.item.toModel() to it.byteCount.toInt() }
}

/**
 * The generated provider interface over a hand-written [SecureStorage].
 *
 * The Rust core calls it. It maps each [PactCoreException] to the generated [PactException], so the
 * core gets the typed category. Unexpected exceptions carry no native details across UniFFI.
 */
internal class SecureStorageBridge(
    private val storage: SecureStorage,
    private val slots: SlotTransfer = NativeSlots,
) : SecureStorageProvider {
    override fun containsItem(item: GeneratedSecretItem): Boolean = bridged {
        storage.contains(item.toModel())
    }

    override fun protectItem(
        item: GeneratedSecretItem,
        policy: GeneratedAccessPolicy,
        transfer: ULong,
    ): GeneratedProtectionLevel = bridged {
        val model = item.toModel()
        val secret = ByteArray(model.byteCount)
        try {
            slots.read(transfer, secret)
            storage.protect(model, policy.toModel(), secret).toGenerated()
        } finally {
            secret.fill(0)
        }
    }

    override fun openItem(
        item: GeneratedSecretItem,
        policy: GeneratedAccessPolicy,
        transfer: ULong,
    ): Boolean = bridged {
        val model = item.toModel()
        val secret = storage.open(model, policy.toModel()) ?: return@bridged false
        try {
            if (secret.size != model.byteCount) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
            slots.write(transfer, secret)
            true
        } finally {
            secret.fill(0)
        }
    }

    override fun deleteItem(item: GeneratedSecretItem): Unit = bridged {
        storage.delete(item.toModel())
    }
}

/**
 * Runs one call of a native provider and maps a [PactCoreException] to the generated
 * [PactException], so the Rust core gets the typed category.
 *
 * The generated exception does not keep the caught exception as its cause: only the category
 * crosses the FFI, so no message of a native exception reaches the core.
 *
 * Each [LinkageError] is also an `InternalFailure`, for example the `UnsatisfiedLinkError` of a
 * missing library or symbol: [NativeSlots] finds the transfer functions of the Rust library when it
 * runs. Other errors, for example `OutOfMemoryError`, are not caught.
 */
// The caught exception is not the cause of the new exception, on purpose: see the comment above.
@Suppress("detekt:SwallowedException")
internal inline fun <T> bridged(call: () -> T): T =
    try {
        call()
    } catch (exception: PactCoreException) {
        throw exception.category.toGenerated()
    } catch (_: CancellationException) {
        throw PactException.Cancelled()
    } catch (_: Exception) {
        throw PactException.InternalFailure()
    } catch (_: LinkageError) {
        throw PactException.InternalFailure()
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
        PactErrorCategory.OUTCOME_UNKNOWN -> PactException.OutcomeUnknown()
    }

internal fun GeneratedSecretItem.toModel(): SecretItem =
    when (this) {
        GeneratedSecretItem.VAULT_DEK_A -> SecretItem.VAULT_DEK_A
        GeneratedSecretItem.VAULT_DEK_B -> SecretItem.VAULT_DEK_B
        GeneratedSecretItem.RECIPIENT_SEED_A -> SecretItem.RECIPIENT_SEED_A
        GeneratedSecretItem.RECIPIENT_SEED_B -> SecretItem.RECIPIENT_SEED_B
        GeneratedSecretItem.STORAGE_PROBE -> SecretItem.STORAGE_PROBE
        GeneratedSecretItem.VAULT_ANCHOR_A -> SecretItem.VAULT_ANCHOR_A
        GeneratedSecretItem.VAULT_ANCHOR_B -> SecretItem.VAULT_ANCHOR_B
    }

internal fun GeneratedAccessPolicy.toModel(): AccessPolicy =
    when (this) {
        GeneratedAccessPolicy.USER_PRESENCE -> AccessPolicy.USER_PRESENCE
        GeneratedAccessPolicy.CURRENT_BIOMETRY -> AccessPolicy.CURRENT_BIOMETRY
        GeneratedAccessPolicy.UNLOCKED_DEVICE -> AccessPolicy.UNLOCKED_DEVICE
    }

internal fun AccessPolicy.toGenerated(): GeneratedAccessPolicy =
    when (this) {
        AccessPolicy.USER_PRESENCE -> GeneratedAccessPolicy.USER_PRESENCE
        AccessPolicy.CURRENT_BIOMETRY -> GeneratedAccessPolicy.CURRENT_BIOMETRY
        AccessPolicy.UNLOCKED_DEVICE -> GeneratedAccessPolicy.UNLOCKED_DEVICE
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
