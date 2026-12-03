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
    /** Checks the alias without loading its key. */
    fun contains(alias: String): Boolean

    /** Creates a wrapping key. The caller checks its protection before use. */
    fun create(alias: String): SecretKey

    /** Reads the protection of this exact key from the provider. */
    fun protectionOf(key: SecretKey): WrappingKeyProtection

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
 *   the adapter rejects it before use.
 */
internal class AndroidKeyStoreWrappingKeys : WrappingKeys {
    override fun contains(alias: String): Boolean = keystore { it.containsAlias(alias) }

    override fun create(alias: String): SecretKey =
        try {
            generate(alias, strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            generate(alias, strongBox = false)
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
                    WrappingKeyProtection.AUTHENTICATORS,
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

    override fun protectionOf(key: SecretKey): WrappingKeyProtection {
        val info =
            try {
                SecretKeyFactory.getInstance(key.algorithm, ANDROID_KEY_STORE)
                    .getKeySpec(key, KeyInfo::class.java) as KeyInfo
            } catch (_: GeneralSecurityException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            } catch (_: ProviderException) {
                throw PactCoreException(PactErrorCategory.STORAGE_FAILURE)
            }
        return WrappingKeyProtection(
            securityLevel = info.securityLevel,
            authenticationRequired = info.isUserAuthenticationRequired,
            hardwareEnforced = info.isUserAuthenticationRequirementEnforcedBySecureHardware,
            validitySeconds = info.userAuthenticationValidityDurationSeconds,
            authenticators = info.userAuthenticationType,
            unlockedDeviceRequired = info.isUnlockedDeviceRequired,
        )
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

/** The access restrictions that KeyInfo reports for one wrapping key. */
internal data class WrappingKeyProtection(
    val securityLevel: Int,
    val authenticationRequired: Boolean,
    val hardwareEnforced: Boolean,
    val validitySeconds: Int,
    val authenticators: Int,
    val unlockedDeviceRequired: Boolean,
) {
    fun requireUserPresence(): ProtectionLevel {
        // KeyInfo documents -1 for each use. Keystore2 reports 0 when AUTH_TIMEOUT is absent.
        val hardwareAuthPerUse =
            authenticationRequired && hardwareEnforced && validitySeconds in -1..0
        if (!hardwareAuthPerUse || authenticators != AUTHENTICATORS || !unlockedDeviceRequired) {
            throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
        }
        return when (securityLevel) {
            KeyProperties.SECURITY_LEVEL_STRONGBOX -> ProtectionLevel.STRONG_BOX
            KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> ProtectionLevel.TRUSTED_ENVIRONMENT
            else -> throw PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY)
        }
    }

    companion object {
        const val AUTHENTICATORS =
            KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
    }
}
