// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.Instrumentation
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith

private const val KEYSTORE = "AndroidKeyStore"

/** A check that a person runs by hand. The Gradle connected run leaves it out. */
internal annotation class OwnerCheck

private class CheckKey(val label: String, val keyAlgorithm: String, val signAlgorithm: String) {
    val alias = "pact.check.biometric.$label"
}

private val KEYS =
    listOf(
        CheckKey("p256", KeyProperties.KEY_ALGORITHM_EC, "SHA256withECDSA"),
        CheckKey(
            "mldsa87",
            KeyProperties.KEY_ALGORITHM_ML_DSA_87,
            KeyProperties.KEY_ALGORITHM_ML_DSA_87,
        ),
    )

/**
 * Check 1 of ADR-054: does a key with the biometric-only access rule still sign after a change of
 * the biometric set. The steps are in docs/DEVICE-TEST-PLAN.md. Each run is one `pactPhase`:
 * `make`, `sign` or `delete`. A refusal of the system is a result: the test prints it and passes.
 */
@OwnerCheck
@RunWith(AndroidJUnit4::class)
class BiometricKeyCheckDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    @Test
    fun biometricKeys() {
        val manager = instrumentation.targetContext.getSystemService(BiometricManager::class.java)
        say("device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
        say("build: ${Build.DISPLAY}, patch ${Build.VERSION.SECURITY_PATCH}")
        say(
            "strong biometric: ${manager.canAuthenticate(Authenticators.BIOMETRIC_STRONG)} (0 = ready)",
        )
        when (InstrumentationRegistry.getArguments().getString("pactPhase")) {
            "make" -> {
                KEYS.forEach { store.deleteEntry(it.alias) }
                KEYS.forEach(::make)
                KEYS.forEach(::sign)
            }
            "sign" -> KEYS.forEach(::sign)
            "delete" -> {
                KEYS.forEach { store.deleteEntry(it.alias) }
                say("deleted")
            }
            else -> error("Set pactPhase to make, sign or delete")
        }
    }

    private fun make(key: CheckKey) =
        attempt("${key.label} make") {
            val spec =
                KeyGenParameterSpec.Builder(key.alias, KeyProperties.PURPOSE_SIGN)
                    .setUnlockedDeviceRequired(true)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    .setInvalidatedByBiometricEnrollment(true)
            if (key.keyAlgorithm == KeyProperties.KEY_ALGORITHM_EC) {
                spec.setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                spec.setDigests(KeyProperties.DIGEST_SHA256)
            } else {
                spec.setDigests(KeyProperties.DIGEST_NONE)
            }
            KeyPairGenerator.getInstance(key.keyAlgorithm, KEYSTORE).run {
                initialize(spec.build())
                generateKeyPair()
            }
            val generated = privateKey(key)
            val info =
                KeyFactory.getInstance(generated.algorithm, KEYSTORE)
                    .getKeySpec(generated, KeyInfo::class.java)
            "OK, security level ${info.securityLevel}, " +
                "authentication types ${info.userAuthenticationType}, " +
                "invalidated by enrollment ${info.isInvalidatedByBiometricEnrollment}, " +
                "enforced by hardware ${info.isUserAuthenticationRequirementEnforcedBySecureHardware}, " +
                "validity ${info.userAuthenticationValidityDurationSeconds}"
        }

    /** One prompt for each signature, as for the approval keys. */
    private fun sign(key: CheckKey) =
        attempt("${key.label} sign") {
            val signature = Signature.getInstance(key.signAlgorithm)
            signature.initSign(privateKey(key))
            authorize(signature, "${key.label} sign")
            signature.update("Pact ADR-054 check 1".toByteArray())
            "SIGNED ${signature.sign().size} bytes"
        }

    private fun privateKey(key: CheckKey): PrivateKey =
        checkNotNull(store.getKey(key.alias, null) as? PrivateKey) { "No key. Run make first." }

    private fun authorize(signature: Signature, title: String) {
        val result = CompletableFuture<Unit>()
        val cancel = CancellationSignal()
        val callback =
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(auth: BiometricPrompt.AuthenticationResult) {
                    result.complete(Unit)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    result.completeExceptionally(
                        IllegalStateException("prompt error $errorCode: $errString"),
                    )
                }
            }
        ActivityScenario.launch(PromptTestActivity::class.java).use { scenario ->
            scenario.onActivity { host ->
                BiometricPrompt.Builder(host)
                    .setTitle(title)
                    .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButton("Cancel", host.mainExecutor) { _, _ ->
                        result.completeExceptionally(IllegalStateException("cancelled"))
                    }
                    .build()
                    .authenticate(
                        BiometricPrompt.CryptoObject(signature),
                        cancel,
                        host.mainExecutor,
                        callback,
                    )
            }
            try {
                result.get(90, TimeUnit.SECONDS)
            } finally {
                cancel.cancel()
            }
        }
    }
}

/** Prints the result of [body], or the full failure. */
internal fun attempt(step: String, body: () -> String) {
    val line =
        runCatching(body)
            .fold(
                { "$step: $it" },
                { failure ->
                    val causes =
                        generateSequence(failure) { it.cause }
                            .joinToString(" <- ") { "${it.javaClass.name}: ${it.message}" }
                    "$step: FAILED, $causes"
                },
            )
    say(line)
}

internal fun say(line: String) {
    val status = Bundle()
    status.putString(Instrumentation.REPORT_KEY_STREAMRESULT, "PACT-CHECK $line\n")
    InstrumentationRegistry.getInstrumentation().sendStatus(2, status)
}
