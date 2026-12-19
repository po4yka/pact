// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.security.ConfirmationPrompt

public enum class AuthenticationSupport {
    SET_LOCK,
    STRONG_BIOMETRIC,
    DEVICE_CREDENTIAL,
    UPDATE_REQUIRED,
    TEMPORARILY_UNAVAILABLE,
    UNAVAILABLE,
}

public data class DeviceSupport(
    public val authentication: AuthenticationSupport,
    public val hardwareKeystore: Boolean,
    public val strongBox: Boolean,
    public val hardwareMlDsa: Boolean,
    public val protectedConfirmation: Boolean,
)

public fun readDeviceSupport(context: Context): DeviceSupport? =
    try {
        val packages = context.packageManager
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        val manager = context.getSystemService(BiometricManager::class.java)
        DeviceSupport(
            authentication =
                authenticationSupport(keyguard.isDeviceSecure, manager::canAuthenticate),
            hardwareKeystore =
                packages.hasSystemFeature(PackageManager.FEATURE_HARDWARE_KEYSTORE, KEYMASTER_4),
            strongBox = packages.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE),
            hardwareMlDsa =
                packages.hasSystemFeature(PackageManager.FEATURE_HARDWARE_KEYSTORE, KEYMINT_5),
            protectedConfirmation =
                protectedConfirmationSupported { ConfirmationPrompt.isSupported(context) },
        )
    } catch (_: RuntimeException) {
        null
    }

/**
 * Whether the device can show a Protected Confirmation prompt (docs/ARCHITECTURE.md §14.4). Few
 * devices support the feature, and AOSP once deprecated it and then reverted the change. A failure
 * of [query], also a missing method in a later platform, therefore reports no support. It does not
 * make the rest of the [DeviceSupport] report unknown, and no other part of the report depends on
 * it.
 */
internal fun protectedConfirmationSupported(query: () -> Boolean): Boolean =
    try {
        query()
    } catch (_: RuntimeException) {
        false
    } catch (_: LinkageError) {
        false
    }

internal fun authenticationSupport(secure: Boolean, check: (Int) -> Int): AuthenticationSupport {
    if (!secure) return AuthenticationSupport.SET_LOCK
    val strong = check(Authenticators.BIOMETRIC_STRONG)
    return when (strong) {
        BiometricManager.BIOMETRIC_SUCCESS -> AuthenticationSupport.STRONG_BIOMETRIC
        else -> credentialSupport(strong, check(Authenticators.DEVICE_CREDENTIAL))
    }
}

private fun credentialSupport(strong: Int, credential: Int): AuthenticationSupport =
    when (credential) {
        BiometricManager.BIOMETRIC_SUCCESS -> AuthenticationSupport.DEVICE_CREDENTIAL
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
            AuthenticationSupport.TEMPORARILY_UNAVAILABLE
        else ->
            when (strong) {
                BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ->
                    AuthenticationSupport.UPDATE_REQUIRED
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                    AuthenticationSupport.TEMPORARILY_UNAVAILABLE
                else -> AuthenticationSupport.UNAVAILABLE
            }
    }

private const val KEYMASTER_4 = 40
private const val KEYMINT_5 = 500
