// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.Instrumentation
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.security.Signature
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith

/** A check that a person runs by hand. The Gradle connected run leaves it out. */
internal annotation class OwnerCheck

private class CheckKey(val label: String, val alias: String, val quantum: Boolean)

private val KEYS =
    listOf(
        CheckKey("p256", BiometricKeyStore.CLASSIC_ALIAS, quantum = false),
        CheckKey("mldsa87", BiometricKeyStore.QUANTUM_ALIAS, quantum = true),
    )

/**
 * Check 1 of ADR-054: does a key with the biometric-only access rule still sign after a change of
 * the biometric set. The steps are in docs/DEVICE-TEST-PLAN.md. Each run is one `pactPhase`:
 * `make`, `sign` or `delete`. A refusal of the system is a result: the test prints it and passes.
 * It makes and opens the keys with [AndroidBiometricKeys], the code of the application, one key at
 * a time. The keys are in the Keystore of the test package.
 */
@OwnerCheck
@RunWith(AndroidJUnit4::class)
class BiometricKeyCheckDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val keys = AndroidBiometricKeys()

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
                KEYS.forEach { keys.delete(it.alias) }
                KEYS.forEach(::make)
                KEYS.forEach(::sign)
            }
            "sign" -> {
                attempt("state of the key") { BiometricKeyStore().state().name }
                KEYS.forEach(::sign)
            }
            "delete" -> {
                KEYS.forEach { keys.delete(it.alias) }
                say("deleted")
            }
            else -> error("Set pactPhase to make, sign or delete")
        }
    }

    private fun make(key: CheckKey) =
        attempt("${key.label} make") {
            keys.generate(key.alias, key.quantum)
            val rule = keys.protectionOf(key.alias)
            "OK, security level ${rule.securityLevel}, " +
                "authentication types ${rule.authenticators}, " +
                "invalidated by enrollment ${rule.invalidatedByEnrollment}, " +
                "enforced by hardware ${rule.hardwareEnforced}, " +
                "validity ${rule.validitySeconds}"
        }

    /** One prompt for each signature, as for the approval keys. */
    private fun sign(key: CheckKey) =
        attempt("${key.label} sign") {
            val signature = keys.signature(key.alias, key.quantum)
            answerPrompt(signature, "${key.label} sign", Authenticators.BIOMETRIC_STRONG)
            signature.update("Pact ADR-054 check 1".toByteArray())
            "SIGNED ${signature.sign().size} bytes"
        }
}

/** Shows one system prompt for [signature] and waits until a person or a script answers it. */
internal fun answerPrompt(signature: Signature, title: String, authenticators: Int) {
    val result = CompletableFuture<Unit>()
    val cancel = CancellationSignal()
    val callback =
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(auth: BiometricPrompt.AuthenticationResult) {
                result.complete(Unit)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                result.completeExceptionally(PromptError(errorCode, errString.toString()))
            }
        }
    ActivityScenario.launch(PromptTestActivity::class.java).use { scenario ->
        scenario.onActivity { host ->
            val prompt =
                BiometricPrompt.Builder(host)
                    .setTitle(title)
                    .setAllowedAuthenticators(authenticators)
            if (authenticators and Authenticators.DEVICE_CREDENTIAL == 0) {
                prompt.setNegativeButton("Cancel", host.mainExecutor) { _, _ ->
                    result.completeExceptionally(IllegalStateException("cancelled"))
                }
            }
            prompt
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

/** The system closed a prompt with the error [code]. */
internal class PromptError(val code: Int, message: String) :
    IllegalStateException("prompt error $code: $message")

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
