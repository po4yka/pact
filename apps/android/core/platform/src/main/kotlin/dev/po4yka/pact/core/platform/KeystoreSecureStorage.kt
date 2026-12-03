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
 * Only [AccessPolicy.USER_PRESENCE] is implemented: each protect and each open shows the system
 * prompt for a strong biometric or the device credential. The other policies fail closed. The
 * adapter needs a secure lock screen. The adapter itself writes no log.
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
    ) : this(
        files = SecretFileStore(File(credentialProtectedNoBackupDirectory(context), DIRECTORY)),
        keys = AndroidKeyStoreWrappingKeys(),
        authorizer = BiometricPromptAuthorizer(promptHost, promptTitle, promptSubtitle),
        deviceIsSecure = { context.getSystemService(KeyguardManager::class.java).isDeviceSecure },
    )

    /** Cancels a pending authorization without acquiring its item lock. */
    public fun retire(): Unit = authorizer.retire()

    override fun contains(item: SecretItem): Boolean =
        lockOf(item).withLock {
            val wrapped = files.exists(item)
            val aliasPresent = keys.contains(alias(item))
            if (wrapped != aliasPresent) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            wrapped
        }

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel =
        lockOf(item).withLock {
            requireSupported(policy)
            if (!deviceIsSecure()) {
                throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
            }
            if (files.exists(item)) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            val alias = alias(item)
            // A key without a file is a leftover of a failed protect. No item exists, so it goes.
            keys.delete(alias)
            var stored = false
            try {
                val key = keys.create(alias)
                val level = keys.protectionOf(key).requireUserPresence()
                val cipher = crypto { newCipher().apply { init(Cipher.ENCRYPT_MODE, key) } }
                val authorized = authorizer.authorize(cipher)
                val ciphertext = crypto {
                    authorized.updateAAD(WrappedSecret.associatedData(item, policy))
                    authorized.doFinal(secret)
                }
                files.write(item, WrappedSecret(policy, authorized.iv, ciphertext).encode())
                stored = true
                level
            } finally {
                // No new item exists after a failure, so its key goes too.
                if (!stored) keys.delete(alias)
            }
        }

    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? =
        lockOf(item).withLock { openLocked(item, policy) }

    private fun openLocked(item: SecretItem, policy: AccessPolicy): ByteArray? {
        requireSupported(policy)
        val wrapped = files.read(item)?.let(WrappedSecret::decode) ?: return null
        // The policy check comes before the prompt, so a mismatch shows no prompt.
        if (wrapped.policy != policy) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        val key =
            keys.get(alias(item)) ?: throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        keys.protectionOf(key).requireUserPresence()
        val cipher = crypto {
            newCipher().apply {
                init(
                    Cipher.DECRYPT_MODE,
                    key,
                    GCMParameterSpec(WrappedSecret.GCM_TAG_BITS, wrapped.iv),
                )
            }
        }
        val authorized = authorizer.authorize(cipher)
        return crypto {
            authorized.updateAAD(WrappedSecret.associatedData(item, policy))
            authorized.doFinal(wrapped.ciphertext)
        }
    }

    override fun delete(item: SecretItem): Unit =
        lockOf(item).withLock {
            files.delete(item)
            keys.delete(alias(item))
        }

    private companion object {
        const val DIRECTORY = "secure-storage"
        const val TRANSFORMATION = "AES/GCM/NoPadding"

        /**
         * The category of a Keystore failure. While the device is locked, a key with
         * `setUnlockedDeviceRequired(true)` fails with an `InvalidKeyException` whose cause is a
         * `KeyStoreException` that requires user authentication (seen on the API 37 emulator).
         */
        fun categoryOf(exception: GeneralSecurityException): PactErrorCategory {
            val cause = exception.cause
            return if (cause is KeyStoreException && cause.requiresUserAuthentication()) {
                PactErrorCategory.LOCKED
            } else {
                PactErrorCategory.STORAGE_FAILURE
            }
        }

        /** One lock for each item, shared by each instance in the process. */
        val itemLocks: Map<SecretItem, ReentrantLock> =
            SecretItem.entries.associateWith { ReentrantLock() }

        fun lockOf(item: SecretItem): ReentrantLock = itemLocks.getValue(item)

        fun alias(item: SecretItem): String = "dev.po4yka.pact.secure-storage.${item.fileName()}"

        fun newCipher(): Cipher = Cipher.getInstance(TRANSFORMATION)

        fun requireSupported(policy: AccessPolicy) {
            when (policy) {
                AccessPolicy.USER_PRESENCE -> Unit
                AccessPolicy.CURRENT_BIOMETRY ->
                    throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
            }
        }

        /**
         * Maps the exceptions of a cipher operation. A locked device is [PactErrorCategory.LOCKED].
         * An invalidated key (for example after the removal of the lock screen) and a wrong tag are
         * a storage failure: the secret is lost, and the core sees it.
         */
        inline fun <T> crypto(call: () -> T): T =
            try {
                call()
            } catch (_: KeyPermanentlyInvalidatedException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            } catch (_: UserNotAuthenticatedException) {
                // The key needs an unlocked device (`setUnlockedDeviceRequired`).
                throw PactCoreException(PactErrorCategory.LOCKED)
            } catch (_: AEADBadTagException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            } catch (exception: GeneralSecurityException) {
                throw PactCoreException(categoryOf(exception))
            } catch (_: IllegalStateException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
    }
}
