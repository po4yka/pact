// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import dev.po4yka.pact.core.ffi.ProtectionLevel
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/** The Keystore keys that wrap the secrets: one AES-256-GCM key for each item. */
internal interface WrappingKeys {
    /**
     * Creates the key [alias], and returns it with the protection level that the Keystore reports.
     */
    fun create(alias: String): Pair<SecretKey, ProtectionLevel>

    /** Returns the key [alias], or `null` if it does not exist. */
    fun get(alias: String): SecretKey?

    /** Deletes the key [alias]. The delete of a missing key succeeds. */
    fun delete(alias: String)
}

/**
 * The keys of the Android Keystore (docs/ARCHITECTURE.md §14.3).
 *
 * Each key:
 * - needs user authentication for each use, with a strong biometric or the device credential, and
 *   works only with the `CryptoObject` of that authentication;
 * - stays valid after a change of the enrolled biometrics. The removal of the secure lock screen
 *   invalidates it;
 * - works only while the device is unlocked;
 * - is in StrongBox when the device has StrongBox, otherwise in the trusted execution environment.
 *   It is never created as a software key on purpose; if the Keystore reports software protection,
 *   the core rejects it.
 */
internal class AndroidKeyStoreWrappingKeys : WrappingKeys {
    override fun create(alias: String): Pair<SecretKey, ProtectionLevel> {
        val key =
            try {
                generate(alias, strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // The device has no StrongBox. The TEE is the strongest Keystore of the device, and
                // the reported level shows it.
                generate(alias, strongBox = false)
            }
        val level =
            try {
                levelOf(key)
            } catch (exception: PactCoreException) {
                delete(alias)
                throw exception
            }
        return key to level
    }

    override fun get(alias: String): SecretKey? = keystore { store ->
        store.getKey(alias, null) as? SecretKey
    }

    override fun delete(alias: String) {
        keystore { store -> if (store.containsAlias(alias)) store.deleteEntry(alias) }
    }

    private fun generate(alias: String, strongBox: Boolean): SecretKey {
        val spec =
            KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                .setKeySize(KEY_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(
                    0,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                )
                .setInvalidatedByBiometricEnrollment(false)
                .setUnlockedDeviceRequired(true)
                .setIsStrongBoxBacked(strongBox)
                .build()
        return try {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
                .apply { init(spec) }
                .generateKey()
        } catch (_: GeneralSecurityException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        } catch (exception: ProviderException) {
            // The Keystore reports a failed generation with this runtime exception. A missing
            // StrongBox passes to the caller, which then uses the TEE.
            throw exception as? StrongBoxUnavailableException
                ?: PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }
    }

    private fun levelOf(key: SecretKey): ProtectionLevel {
        val info =
            try {
                SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEY_STORE)
                    .getKeySpec(key, KeyInfo::class.java) as KeyInfo
            } catch (_: GeneralSecurityException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
        return when (info.securityLevel) {
            KeyProperties.SECURITY_LEVEL_STRONGBOX -> ProtectionLevel.STRONG_BOX
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> ProtectionLevel.TRUSTED_ENVIRONMENT
            KeyProperties.SECURITY_LEVEL_SOFTWARE -> ProtectionLevel.SOFTWARE
            // An unknown level is not claimed as hardware.
            else -> throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
        }
    }

    private inline fun <T> keystore(call: (KeyStore) -> T): T =
        try {
            call(KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) })
        } catch (_: GeneralSecurityException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        } catch (_: java.io.IOException) {
            throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
        }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEY_BITS = 256
    }
}
