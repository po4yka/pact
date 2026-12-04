// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.KeyguardManager
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.AccessPolicy
import javax.crypto.SecretKeyFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The `KeyInfo` of a wrapping key that the production key spec creates (docs/ARCHITECTURE.md
 * §14.3).
 *
 * The test only reads the key properties. It shows no prompt and does not use the key. The device
 * needs a secure lock screen (for example `adb shell locksettings set-pin 1111`). This test is not
 * in the CI test jobs.
 */
@RunWith(AndroidJUnit4::class)
class WrappingKeyInfoDeviceTest {
    private val keys = AndroidKeyStoreWrappingKeys()

    @Before
    fun setUp() {
        val keyguard =
            InstrumentationRegistry.getInstrumentation()
                .targetContext
                .getSystemService(KeyguardManager::class.java)
        assumeTrue("The device needs a secure lock screen", keyguard.isDeviceSecure)
        keys.delete(ALIAS)
    }

    @After
    fun tearDown() {
        keys.delete(ALIAS)
    }

    private fun createdKeyInfo(): KeyInfo {
        val key = keys.create(ALIAS, AccessPolicy.USER_PRESENCE)
        return SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
    }

    @Test
    fun theWrappingKeyHasThePromisedRestrictions() {
        val info = createdKeyInfo()

        // A new biometric enrollment must not destroy the key and with it the vault.
        assertFalse(info.isInvalidatedByBiometricEnrollment)
        assertTrue(info.isUserAuthenticationRequired)
        assertTrue(info.userAuthenticationValidityDurationSeconds in -1..0)
        assertEquals(
            KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            info.userAuthenticationType,
        )
        assertTrue(info.isUnlockedDeviceRequired)
    }

    @Test
    fun secureHardwareEnforcesTheAuthentication() {
        val info = createdKeyInfo()
        // An emulator has only a software KeyMint, so it cannot show this.
        assumeTrue(
            "The key is not in the TEE or StrongBox",
            info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX,
        )
        assertTrue(info.isUserAuthenticationRequirementEnforcedBySecureHardware)
    }

    private companion object {
        const val ALIAS = "pact.test.wrapping-key-info"
    }
}
