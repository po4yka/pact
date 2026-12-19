// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceSupportTest {
    @Test
    fun noScreenLockRequiresSetupBeforeAnyPrompt() {
        assertEquals(
            AuthenticationSupport.SET_LOCK,
            authenticationSupport(false) { error("Unexpected query") },
        )
    }

    @Test
    fun aCredentialWorksWithoutStrongBiometricEnrollment() {
        val methods = mutableListOf<Int>()
        val support =
            authenticationSupport(true) {
                methods.add(it)
                if (it == Authenticators.BIOMETRIC_STRONG)
                    BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
                else BiometricManager.BIOMETRIC_SUCCESS
            }
        assertEquals(
            listOf(Authenticators.BIOMETRIC_STRONG, Authenticators.DEVICE_CREDENTIAL),
            methods,
        )
        assertEquals(AuthenticationSupport.DEVICE_CREDENTIAL, support)
    }

    @Test
    fun aStrongBiometricNeedsNoFallback() {
        val support =
            authenticationSupport(true) {
                assertEquals(Authenticators.BIOMETRIC_STRONG, it)
                BiometricManager.BIOMETRIC_SUCCESS
            }
        assertEquals(AuthenticationSupport.STRONG_BIOMETRIC, support)
    }

    @Test
    fun temporaryFailuresAndUpdateRequirementsHaveSeparateGuidance() {
        assertEquals(
            AuthenticationSupport.TEMPORARILY_UNAVAILABLE,
            authenticationSupport(true) { BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE },
        )
        assertEquals(
            AuthenticationSupport.UPDATE_REQUIRED,
            authenticationSupport(true) {
                BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED
            },
        )
        assertEquals(
            AuthenticationSupport.UNAVAILABLE,
            authenticationSupport(true) { BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE },
        )
    }

    @Test
    fun protectedConfirmationReportsTheAnswerOfThePlatform() {
        assertTrue(protectedConfirmationSupported { true })
        assertFalse(protectedConfirmationSupported { false })
    }

    @Test
    fun aFailureOfProtectedConfirmationReportsNoSupport() {
        assertFalse(protectedConfirmationSupported { throw SecurityException("no service") })
        assertFalse(protectedConfirmationSupported { throw NoSuchMethodError("isSupported") })
    }
}
