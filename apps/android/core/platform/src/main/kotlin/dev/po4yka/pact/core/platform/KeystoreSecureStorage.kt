// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.KeyguardManager
import android.content.Context
import android.security.KeyStoreException
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.UserNotAuthenticatedException
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import dev.po4yka.pact.core.ffi.SecureStorage
import java.io.File
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.concurrent.CancellationException
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import kotlin.concurrent.withLock

/**
 * The secure storage of the Rust core on Android: each secret is encrypted with its own Keystore
 * AES-256-GCM key, and the ciphertext is in a file under `noBackupFilesDir` (docs/ARCHITECTURE.md
 * §14.3, §14.8; docs/CRYPTOGRAPHY.md §9.2).
 *
 * With [AccessPolicy.USER_PRESENCE], each protect and each open shows the system prompt for a
 * strong biometric or the device credential. With [AccessPolicy.UNLOCKED_DEVICE], no prompt shows;
 * the key works only while the device is unlocked. [AccessPolicy.CURRENT_BIOMETRY] fails closed.
 * The adapter needs a secure lock screen. The adapter itself writes no log.
 *
 * Each protect creates a new Keystore key and each delete destroys it, so a restored older file of
 * an item fails authentication (the vault rollback anchor, docs/VAULT-AND-ARCHIVE.md).
 *
 * The calls for one item are serialized in the process, also across instances, so a second call
 * cannot delete the key of a call that waits on the prompt. The lock is a Kotlin lock; the Rust
 * core holds no lock during the call (docs/ARCHITECTURE.md §15.4).
 */
public class KeystoreSecureStorage
internal constructor(
    private val files: SecretFileStore,
    private val keys: WrappingKeys,
    private val authorizer: CipherAuthorizer,
    private val domain: VaultDomain = VaultDomain.DEFAULT,
    private val deviceIsSecure: () -> Boolean,
) : SecureStorage {
    /**
     * Creates the adapter of the application [context]. The prompt shows on the activity of
     * [promptHost], with [promptTitle] and [promptSubtitle].
     */
    public constructor(
        context: Context,
        promptHost: PromptHost,
        promptTitle: CharSequence,
        promptSubtitle: CharSequence,
    ) : this(context, promptHost, promptTitle, promptSubtitle, VaultDomain.DEFAULT)

    internal constructor(
        context: Context,
        promptHost: PromptHost,
        promptTitle: CharSequence,
        promptSubtitle: CharSequence,
        domain: VaultDomain,
    ) : this(
        files =
            SecretFileStore(
                File(credentialProtectedNoBackupDirectory(context), "${domain.prefix}$DIRECTORY"),
            ),
        keys = AndroidKeyStoreWrappingKeys(),
        authorizer = BiometricPromptAuthorizer(promptHost, promptTitle, promptSubtitle),
        deviceIsSecure = { context.getSystemService(KeyguardManager::class.java).isDeviceSecure },
        domain = domain,
    )

    /** Cancels a pending authorization without acquiring its item lock. */
    public fun retire(): Unit = authorizer.retire()

    override fun contains(item: SecretItem): Boolean =
        withItem(item) {
            val wrapped = files.exists(item)
            val aliasPresent = keys.contains(alias(item))
            if (wrapped != aliasPresent) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            wrapped
        }

    /** A process exit during the first prompt can leave an alias without a wrapped item. */
    internal fun recoverUnpublishedJournalKey(canInitialize: () -> Boolean) {
        check(domain == VaultDomain.REQUESTS)
        val item = SecretItem.VAULT_DEK_A
        withItem(item) {
            if (!files.exists(item) && keys.contains(alias(item)) && canInitialize()) {
                keys.delete(alias(item))
            }
        }
    }

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel =
        withItem(item) {
            requireSupported(policy)
            if (secret.size != item.byteCount)
                throw PactCoreException(PactErrorCategory.MALFORMED_INPUT)
            requireSecureDevice()
            val alias = alias(item)
            if (files.exists(item) || keys.contains(alias)) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
            var stored = false
            try {
                val key = keys.create(alias, policy)
                val level = keys.protectionOf(key).require(policy)
                val cipher = newCipher().apply { init(Cipher.ENCRYPT_MODE, key) }
                val authorized = authorize(cipher, policy)
                authorized.updateAAD(WrappedSecret.associatedData(item, policy))
                val ciphertext = authorized.doFinal(secret)
                files.write(item, WrappedSecret(policy, authorized.iv, ciphertext).encode())
                stored = true
                level
            } finally {
                if (!stored) {
                    if (files.exists(item)) files.delete(item)
                    keys.delete(alias)
                }
            }
        }

    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? =
        withItem(item) { openLocked(item, policy) }

    private fun openLocked(item: SecretItem, policy: AccessPolicy): ByteArray? {
        requireSupported(policy)
        val wrapped = files.read(item)?.let { WrappedSecret.decode(it, item) } ?: return null
        if (wrapped.policy != policy) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        if (policy == AccessPolicy.UNLOCKED_DEVICE) requireSecureDevice()
        val key =
            keys.get(alias(item)) ?: throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        keys.protectionOf(key).require(policy)
        val cipher =
            newCipher().apply {
                init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(WrappedSecret.GCM_TAG_BITS, wrapped.iv),
                )
            }
        val authorized = authorize(cipher, policy)
        authorized.updateAAD(WrappedSecret.associatedData(item, policy))
        return authorized.doFinal(wrapped.ciphertext)
    }

    private fun requireSecureDevice() {
        if (!deviceIsSecure()) throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
    }

    /** Only a key with user authentication needs the prompt and its `CryptoObject`. */
    private fun authorize(cipher: Cipher, policy: AccessPolicy): Cipher =
        if (policy == AccessPolicy.USER_PRESENCE) authorizer.authorize(cipher) else cipher

    override fun delete(item: SecretItem): Unit =
        withItem(item) {
            files.delete(item)
            keys.delete(alias(item))
        }

    private fun alias(item: SecretItem): String =
        "dev.po4yka.pact.${domain.prefix}secure-storage.${item.fileName()}"

    private companion object {
        const val DIRECTORY = "secure-storage"
        const val TRANSFORMATION = "AES/GCM/NoPadding"

        /** One lock for each item, shared by each instance in the process. */
        val itemLocks: Map<SecretItem, ReentrantLock> =
            SecretItem.entries.associateWith { ReentrantLock() }

        fun newCipher(): Cipher = Cipher.getInstance(TRANSFORMATION)

        fun requireSupported(policy: AccessPolicy) {
            when (policy) {
                AccessPolicy.USER_PRESENCE,
                AccessPolicy.UNLOCKED_DEVICE -> Unit
                AccessPolicy.CURRENT_BIOMETRY ->
                    throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
            }
        }

        /**
         * Maps failures of the entire slot operation, including cleanup. A locked device is
         * [PactErrorCategory.LOCKED]. An invalidated key (for example after the removal of the lock
         * screen) and a wrong tag are a storage failure: the secret is lost, and the core sees it.
         */
        inline fun <T> withItem(item: SecretItem, call: () -> T): T =
            try {
                itemLocks.getValue(item).withLock(call)
            } catch (_: KeyPermanentlyInvalidatedException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            } catch (_: UserNotAuthenticatedException) {
                throw PactCoreException(PactErrorCategory.LOCKED)
            } catch (_: AEADBadTagException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            } catch (exception: GeneralSecurityException) {
                throw providerFailure(exception)
            } catch (exception: ProviderException) {
                throw providerFailure(exception)
            } catch (_: CancellationException) {
                throw PactCoreException(PactErrorCategory.CANCELLED)
            } catch (_: IllegalStateException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
    }
}

/** Android can wrap a locked-device error in a checked or unchecked provider exception. */
internal fun providerFailure(exception: Exception): PactCoreException {
    val locked =
        generateSequence<Throwable>(exception) { it.cause }
            .take(MAX_PROVIDER_CAUSES)
            .any {
                it is UserNotAuthenticatedException ||
                    (it is KeyStoreException && it.requiresUserAuthentication())
            }
    return PactCoreException(
        if (locked) PactErrorCategory.LOCKED else PactErrorCategory.STORAGE_FAILURE,
    )
}

private const val MAX_PROVIDER_CAUSES = 8
