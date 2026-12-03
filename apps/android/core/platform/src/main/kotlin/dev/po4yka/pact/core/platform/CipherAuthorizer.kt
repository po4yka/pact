// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.platform

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.Looper
import dev.po4yka.pact.core.ffi.PactCoreException
import dev.po4yka.pact.core.ffi.PactErrorCategory
import java.security.ProviderException
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher

/** The user authorization of one operation of a Keystore key that needs it. */
internal fun interface CipherAuthorizer {
    /**
     * Blocks the calling thread until the user authorizes [cipher], and returns the authorized
     * cipher. Throws [PactCoreException] if the user does not authorize it.
     */
    fun authorize(cipher: Cipher): Cipher

    /** Disables the authorizer and cancels an active prompt. */
    fun retire() {}
}

/** Gives the activity that shows the system prompt. */
public fun interface PromptHost {
    /** Returns the resumed activity, or `null` if the application shows none. */
    public fun foregroundActivity(): Activity?
}

/**
 * The [CipherAuthorizer] of the platform `BiometricPrompt` with a `CryptoObject`
 * (docs/PLATFORM-STACK.md §3.8, docs/ARCHITECTURE.md §14.3).
 *
 * The prompt accepts a strong biometric or the device credential. The authorization is bound to the
 * one cipher operation; no result is stored as a general authentication.
 */
internal class BiometricPromptAuthorizer(
    private val host: PromptHost,
    private val title: CharSequence,
    private val subtitle: CharSequence,
) : CipherAuthorizer {
    private val retired = AtomicBoolean()
    private val active = AtomicReference<CancellationSignal?>()

    override fun retire() {
        retired.set(true)
        active.get()?.cancel()
    }

    override fun authorize(cipher: Cipher): Cipher {
        val activity = promptActivity()
        val result = CompletableFuture<Cipher>()
        val signal = CancellationSignal()
        if (!active.compareAndSet(null, signal))
            throw PactCoreException(PactErrorCategory.STALE_STATE)
        try {
            requireActive()
            activity.mainExecutor.execute {
                if (retired.get() || host.foregroundActivity() !== activity) {
                    result.completeExceptionally(PactCoreException(PactErrorCategory.CANCELLED))
                } else {
                    showPrompt(activity, cipher, signal, result)
                }
            }
            val authorized = await(result, signal)
            requireActive()
            return authorized
        } finally {
            active.compareAndSet(signal, null)
        }
    }

    private fun requireActive() {
        if (retired.get()) throw PactCoreException(PactErrorCategory.LOCKED)
    }

    /** Returns the activity of the prompt. The call must not run on the main thread. */
    private fun promptActivity(): Activity {
        // The prompt needs the main thread; a wait there would never end.
        if (Looper.getMainLooper().isCurrentThread) {
            throw PactCoreException(PactErrorCategory.INTERNAL_FAILURE)
        }
        return host.foregroundActivity() ?: throw PactCoreException(PactErrorCategory.CANCELLED)
    }

    /** Runs on the main thread. Each exception becomes the result of this authorization. */
    private fun showPrompt(
        activity: Activity,
        cipher: Cipher,
        signal: CancellationSignal,
        result: CompletableFuture<Cipher>,
    ) {
        // An exception on the main thread would stop the process.
        try {
            BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(
                    Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL,
                )
                .build()
                .authenticate(
                    BiometricPrompt.CryptoObject(cipher),
                    signal,
                    activity.mainExecutor,
                    Callback(result),
                )
        } catch (_: SecurityException) {
            result.completeExceptionally(
                PactCoreException(PactErrorCategory.UNSUPPORTED_CAPABILITY),
            )
        } catch (exception: ProviderException) {
            result.completeExceptionally(providerFailure(exception))
        } catch (_: CancellationException) {
            result.completeExceptionally(PactCoreException(PactErrorCategory.CANCELLED))
        } catch (_: RuntimeException) {
            result.completeExceptionally(PactCoreException(PactErrorCategory.INTERNAL_FAILURE))
        }
    }

    /** Waits for the answer of the user. A timeout or an interrupt cancels the prompt. */
    private fun await(result: CompletableFuture<Cipher>, signal: CancellationSignal): Cipher {
        val failure =
            try {
                return result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                signal.cancel()
                PactErrorCategory.CANCELLED
            } catch (_: InterruptedException) {
                signal.cancel()
                Thread.currentThread().interrupt()
                PactErrorCategory.CANCELLED
            } catch (exception: ExecutionException) {
                (exception.cause as? PactCoreException)?.category
                    ?: PactErrorCategory.INTERNAL_FAILURE
            }
        throw PactCoreException(failure)
    }

    private class Callback(private val result: CompletableFuture<Cipher>) :
        BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(authResult: BiometricPrompt.AuthenticationResult) {
            val cipher = authResult.cryptoObject?.cipher
            if (cipher == null) {
                result.completeExceptionally(
                    PactCoreException(PactErrorCategory.INTERNAL_FAILURE),
                )
            } else {
                result.complete(cipher)
            }
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            // The error text is not kept: the category is enough, and a log gets no prompt text.
            result.completeExceptionally(PactCoreException(categoryOf(errorCode)))
        }

        // A rejected attempt is not an error: the prompt stays and the user can try again.
        override fun onAuthenticationFailed() = Unit
    }

    internal companion object {
        const val TIMEOUT_SECONDS: Long = 120

        fun categoryOf(errorCode: Int): PactErrorCategory =
            when (errorCode) {
                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT,
                // The sensor is busy for a short time; a later call can work.
                BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE -> PactErrorCategory.CANCELLED
                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
                BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT -> PactErrorCategory.LOCKED
                BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
                BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS,
                BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL,
                BiometricPrompt.BIOMETRIC_ERROR_NOT_ENABLED_FOR_APPS,
                BiometricPrompt.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ->
                    PactErrorCategory.UNSUPPORTED_CAPABILITY
                // A fault of the platform is not reported as a decision of the user.
                else -> PactErrorCategory.INTERNAL_FAILURE
            }
    }
}
