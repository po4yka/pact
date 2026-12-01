// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.KeyguardManager
import android.content.Context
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
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * The secure storage of the Rust core on Android: each secret is encrypted with its own Keystore
 * AES-256-GCM key, and the ciphertext is in a file under `noBackupFilesDir` (docs/ARCHITECTURE.md
 * §14.3, §14.8; docs/CRYPTOGRAPHY.md §9.2).
 *
 * Only [AccessPolicy.USER_PRESENCE] is implemented: each protect and each open shows the system
 * prompt for a strong biometric or the device credential. The other policies fail closed. The
 * adapter needs a secure lock screen. It writes nothing to a log.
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
        files = SecretFileStore(File(context.noBackupFilesDir, DIRECTORY)),
        keys = AndroidKeyStoreWrappingKeys(),
        authorizer = BiometricPromptAuthorizer(promptHost, promptTitle, promptSubtitle),
        deviceIsSecure = { context.getSystemService(KeyguardManager::class.java).isDeviceSecure },
    )

    override fun protect(
        item: SecretItem,
        policy: AccessPolicy,
        secret: ByteArray,
    ): ProtectionLevel {
        requireSupported(policy)
        if (!deviceIsSecure()) throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
        if (files.exists(item)) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        val alias = alias(item)
        // A key without a file is a leftover of a failed protect. No item exists, so it goes.
        keys.delete(alias)
        val (key, level) = keys.create(alias)
        var stored = false
        try {
            val cipher = crypto { newCipher().apply { init(Cipher.ENCRYPT_MODE, key) } }
            val authorized = authorizer.authorize(cipher)
            val ciphertext = crypto {
                authorized.updateAAD(WrappedSecret.associatedData(item, policy))
                authorized.doFinal(secret)
            }
            files.write(item, WrappedSecret(policy, authorized.iv, ciphertext).encode())
            stored = true
        } finally {
            // No item exists after a failure, so its key goes too.
            if (!stored) keys.delete(alias)
        }
        return level
    }

    override fun open(item: SecretItem, policy: AccessPolicy): ByteArray? {
        requireSupported(policy)
        val wrapped = files.read(item)?.let(WrappedSecret::decode) ?: return null
        // The policy check comes before the prompt, so a mismatch shows no prompt.
        if (wrapped.policy != policy) throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        val key =
            keys.get(alias(item)) ?: throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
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

    override fun delete(item: SecretItem) {
        files.delete(item)
        keys.delete(alias(item))
    }

    private companion object {
        const val DIRECTORY = "secure-storage"
        const val TRANSFORMATION = "AES/GCM/NoPadding"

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
         * Maps the exceptions of a cipher operation. A locked device is
         * [PactErrorCategory.LOCKED]. An invalidated key (for example after the removal of the lock
         * screen) and a wrong tag are a storage failure: the secret is lost, and the core sees it.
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
            } catch (_: GeneralSecurityException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            } catch (_: IllegalStateException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
    }
}
