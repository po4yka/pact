// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Bundle
import android.os.CancellationSignal
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.po4yka.pact.core.ffi.AccessPolicy
import dev.po4yka.pact.core.ffi.ProtectionLevel
import dev.po4yka.pact.core.ffi.SecretItem
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.SecretKey
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The normal suite checks a round trip. tools/keymint.py runs each operation in a separate process
 * so that a tester can change enrollment between operations.
 */
@RunWith(AndroidJUnit4::class)
class BiometricEnrollmentDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val item = SecretItem.STORAGE_PROBE
    private val policy = AccessPolicy.USER_PRESENCE

    @Test
    fun theProbeOpensWithTheOriginalKey() {
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("pactPhase")
        val id =
            if (phase == null) UUID.randomUUID() else UUID.fromString(args.getString("pactRun"))
        val name = "pact.test.enrollment.$id"
        val directory = File(context.noBackupFilesDir, name)
        val keys = ProbeKeys(name)
        fun cleanup() {
            keys.deleteProbe()
            check(directory.deleteRecursively())
        }
        if (phase == "cleanup") {
            cleanup()
            return
        }
        val lock = context.getSystemService(KeyguardManager::class.java)
        check(lock.isDeviceSecure && !lock.isDeviceLocked)
        if (phase != null) {
            val manager = context.getSystemService(BiometricManager::class.java)
            check(
                manager.canAuthenticate(Authenticators.BIOMETRIC_STRONG) ==
                    BiometricManager.BIOMETRIC_SUCCESS,
            )
        }
        val probe = MessageDigest.getInstance("SHA-256").digest(id.toString().toByteArray())
        try {
            ActivityScenario.launch(PromptTestActivity::class.java).use { scenario ->
                lateinit var host: Activity
                scenario.onActivity { host = it }
                val prompt =
                    if (phase == null) {
                        BiometricPromptAuthorizer(
                            { host },
                            "Pact test",
                            "Confirm the test operation",
                        )
                    } else {
                        EnrollmentPrompt(host, phase == "credential")
                    }
                val storage =
                    KeystoreSecureStorage(SecretFileStore(directory), keys, prompt) {
                        lock.isDeviceSecure
                    }
                when (phase) {
                    null -> {
                        storage.protect(item, policy, probe)
                        verify(storage, probe)
                    }
                    "create" -> storage.protect(item, policy, probe)
                    "baseline",
                    "added",
                    "credential",
                    "removed" -> verify(storage, probe)
                    else -> error("Unknown enrollment phase")
                }
                if (phase != null) {
                    val result = Bundle()
                    result.putString("pactLevel", keys.level().name)
                    result.putString("pactStep", "$id.$phase")
                    instrumentation.sendStatus(2, result)
                }
            }
        } finally {
            if (phase == null) cleanup()
        }
    }

    private fun verify(storage: KeystoreSecureStorage, probe: ByteArray) {
        val opened = checkNotNull(storage.open(item, policy))
        try {
            check(opened.contentEquals(probe))
        } finally {
            opened.fill(0)
        }
    }
}

/** Each run uses one alias in the test APK. Only the create phase can generate a key. */
private class ProbeKeys(
    private val name: String,
    private val hardware: AndroidKeyStoreWrappingKeys = AndroidKeyStoreWrappingKeys(),
) : WrappingKeys by hardware {
    override fun contains(alias: String): Boolean = hardware.contains(name)

    override fun create(alias: String, policy: AccessPolicy): SecretKey =
        hardware.create(name, policy)

    override fun get(alias: String): SecretKey? = hardware.get(name)

    override fun delete(alias: String) = deleteProbe()

    fun deleteProbe() = hardware.delete(name)

    fun level(): ProtectionLevel =
        hardware.protectionOf(checkNotNull(hardware.get(name))).require(AccessPolicy.USER_PRESENCE)
}

/** Restrict each system prompt to the authentication method required for this phase. */
private class EnrollmentPrompt(private val host: Activity, private val credential: Boolean) :
    CipherAuthorizer {
    override fun authorize(cipher: Cipher): Cipher {
        val result = CompletableFuture<Cipher>()
        val signal = CancellationSignal()
        val prompt = BiometricPrompt.Builder(host).setTitle("Pact enrollment test")
        if (credential) {
            prompt.setAllowedAuthenticators(Authenticators.DEVICE_CREDENTIAL)
        } else {
            prompt.setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG)
            prompt.setNegativeButton("Cancel", host.mainExecutor) { _, _ -> result.cancel(false) }
        }
        val callback =
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(auth: BiometricPrompt.AuthenticationResult) {
                    val expected =
                        if (credential) BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL
                        else BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC
                    if (
                        auth.authenticationType == expected && auth.cryptoObject?.cipher === cipher
                    ) {
                        result.complete(cipher)
                    } else {
                        result.cancel(false)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    result.cancel(false)
                }
            }
        try {
            prompt
                .build()
                .authenticate(
                    BiometricPrompt.CryptoObject(cipher),
                    signal,
                    host.mainExecutor,
                    callback,
                )
            return result.get(90, TimeUnit.SECONDS)
        } finally {
            signal.cancel()
        }
    }
}
