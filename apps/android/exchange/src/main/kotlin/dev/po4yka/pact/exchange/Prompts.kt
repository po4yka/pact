// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.exchange

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.ConfirmationCallback
import android.security.ConfirmationPrompt
import java.security.Signature
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import uniffi.approval_exchange.ExchangeException

internal class Prompts(private val activity: ExchangeActivity) {
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    @Volatile private var retired = false
    private var cancel: (() -> Unit)? = null

    fun requireActive() {
        if (retired || !activity.resumed || keyguard.isDeviceLocked) {
            throw ExchangeException.Cancelled()
        }
        if (!keyguard.isDeviceSecure) throw ExchangeException.Unavailable()
    }

    fun retire() {
        retired = true
        cancel?.invoke()
    }

    fun authorize(operation: Signature, title: Int, step: String) {
        await<Unit> { result ->
            val signal = CancellationSignal()
            val prompt =
                BiometricPrompt.Builder(activity)
                    .setTitle(activity.getString(title))
                    .setSubtitle(step)
                    .setAllowedAuthenticators(
                        Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL,
                    )
                    .build()
            val callback =
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        event: BiometricPrompt.AuthenticationResult,
                    ) {
                        if (event.cryptoObject?.signature === operation) result.complete(Unit)
                        else result.completeExceptionally(ExchangeException.Rejected())
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        val failure =
                            when (code) {
                                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                                BiometricPrompt.BIOMETRIC_ERROR_CANCELED ->
                                    ExchangeException.Cancelled()
                                BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT ->
                                    ExchangeException.AuthorizationTimeout()
                                else -> ExchangeException.Unavailable()
                            }
                        result.completeExceptionally(failure)
                    }
                }
            prompt.authenticate(
                BiometricPrompt.CryptoObject(operation),
                signal,
                activity.mainExecutor,
                callback,
            )
            signal::cancel
        }
    }

    fun confirm(text: String, extra: ByteArray): ByteArray = await { result ->
        val prompt =
            ConfirmationPrompt.Builder(activity).setPromptText(text).setExtraData(extra).build()
        prompt.presentPrompt(
            activity.mainExecutor,
            object : ConfirmationCallback() {
                override fun onConfirmed(dataThatWasConfirmed: ByteArray) {
                    result.complete(dataThatWasConfirmed)
                }

                override fun onDismissed() {
                    result.completeExceptionally(ExchangeException.Cancelled())
                }

                override fun onCanceled() {
                    result.completeExceptionally(ExchangeException.Cancelled())
                }

                override fun onError(e: Throwable) {
                    result.completeExceptionally(ExchangeException.Unavailable())
                }
            },
        )
        prompt::cancelPrompt
    }

    private fun <T> await(start: (CompletableFuture<T>) -> (() -> Unit)): T {
        requireActive()
        val result = CompletableFuture<T>()
        activity.runOnUiThread {
            try {
                requireActive()
                if (!result.isDone) {
                    val stop = start(result)
                    cancel = {
                        if (
                            result.completeExceptionally(ExchangeException.Cancelled()) ||
                                result.isCancelled
                        ) {
                            try {
                                stop()
                            } catch (_: Exception) {
                                retired = true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                result.completeExceptionally(ExchangeException.Unavailable())
            }
        }
        try {
            return result.get(120, TimeUnit.SECONDS).also { requireActive() }
        } catch (failure: ExecutionException) {
            throw failure.cause as? ExchangeException ?: ExchangeException.Unavailable()
        } catch (_: TimeoutException) {
            throw ExchangeException.AuthorizationTimeout()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ExchangeException.Cancelled()
        } finally {
            result.cancel(false)
            activity.runOnUiThread {
                cancel?.invoke()
                cancel = null
            }
        }
    }
}
