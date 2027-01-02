// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.SigningAction
import dev.po4yka.pact.core.platform.PromptHost
import java.security.Signature
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * The system authorization prompt of one signature of an action (docs/DESIGN.md §5.2.3).
 *
 * The title names the action, and the subtitle names the step when an action has two prompts. The
 * prompt names no amount, payee, contact, or device, because the screen protection does not cover a
 * system prompt (docs/DESIGN.md §9.1). The key of [Signature] keeps its per-use ACL: each prompt
 * authorizes exactly one signature operation (docs/ARCHITECTURE.md §13.3). The prompt of the
 * biometric key (ADR-054) permits only a strong biometric, without a passcode.
 */
class AuthorizationPrompt(private val activity: Activity, private val host: PromptHost? = null) {
    /**
     * Shows the prompt for [signature] and returns when the user authorized it.
     *
     * @throws DecisionException if the prompt fails, is cancelled, times out, or is locked out.
     */
    suspend fun authorize(
        signature: Signature,
        action: SigningAction,
        step: AuthorizationStep,
        biometricOnly: Boolean = false,
    ) {
        withContext(Dispatchers.Main) {
            if (host != null && host.foregroundActivity() !== activity) {
                throw DecisionException(DecisionFailure.Cancelled)
            }
            suspendCancellableCoroutine { continuation ->
                val cancel = CancellationSignal()
                continuation.invokeOnCancellation { cancel.cancel() }
                val negative = {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            DecisionException(DecisionFailure.Cancelled),
                        )
                    }
                }
                prompt(action, step, negative.takeIf { biometricOnly })
                    .authenticate(
                        BiometricPrompt.CryptoObject(signature),
                        cancel,
                        activity.mainExecutor,
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(
                                result: BiometricPrompt.AuthenticationResult,
                            ) {
                                if (host != null && host.foregroundActivity() !== activity) {
                                    continuation.resumeWithException(
                                        DecisionException(DecisionFailure.Cancelled),
                                    )
                                } else if (result.cryptoObject?.signature === signature) {
                                    continuation.resume(Unit)
                                } else {
                                    continuation.resumeWithException(
                                        DecisionException(DecisionFailure.Failed),
                                    )
                                }
                            }

                            override fun onAuthenticationError(code: Int, message: CharSequence) {
                                continuation.resumeWithException(
                                    DecisionException(authorizationFailure(code)),
                                )
                            }
                        },
                    )
            }
        }
    }

    /** A prompt with [negative] permits only a strong biometric, and its button cancels. */
    private fun builder(title: Int, negative: (() -> Unit)?): BiometricPrompt.Builder {
        val builder = BiometricPrompt.Builder(activity).setTitle(activity.getString(title))
        if (negative == null) {
            return builder.setAllowedAuthenticators(
                Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL,
            )
        }
        return builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG).setNegativeButton(
            activity.getString(android.R.string.cancel),
            activity.mainExecutor,
        ) { _, _ ->
            negative()
        }
    }

    private fun prompt(
        action: SigningAction,
        step: AuthorizationStep,
        negative: (() -> Unit)?,
    ): BiometricPrompt {
        val title =
            when (action) {
                SigningAction.Request -> R.string.prompt_request
                SigningAction.Revocation -> R.string.prompt_revocation
                SigningAction.DeviceProof -> R.string.prompt_device_proof
                SigningAction.ManagementProof -> R.string.prompt_management_proof
                SigningAction.RemoteProof,
                SigningAction.RemoteManagement -> R.string.prompt_remote
                SigningAction.Pairing,
                SigningAction.PairingManagement -> R.string.prompt_pairing
                SigningAction.Witness -> R.string.prompt_witness
                SigningAction.Admission -> R.string.prompt_admission
                SigningAction.Introduction -> R.string.prompt_introduction
                SigningAction.Rotation -> R.string.prompt_rotation
                SigningAction.TrustUpdate -> R.string.prompt_update
                SigningAction.TrustPolicy -> R.string.prompt_policy
                SigningAction.Approve -> R.string.prompt_approve
                SigningAction.Decline -> R.string.prompt_decline
                SigningAction.NoObjection -> R.string.opinion_approve
                SigningAction.AdvisedAgainst -> R.string.opinion_decline
            }
        val builder = builder(title, negative)
        if (step.total > 1) {
            builder.setSubtitle(
                activity.getString(
                    R.string.prompt_step,
                    step.position.toString(),
                    step.total.toString(),
                ),
            )
        }
        return builder.build()
    }
}

/**
 * The failure of a prompt error [code] of [BiometricPrompt]. Each kind has its own text
 * (docs/DESIGN.md §5.6).
 */
internal fun authorizationFailure(code: Int): DecisionFailure =
    when (code) {
        BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
        BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> DecisionFailure.Cancelled
        BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT -> DecisionFailure.Timeout
        BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
        BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT -> DecisionFailure.Lockout
        BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE,
        BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
        BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS,
        BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL,
        BiometricPrompt.BIOMETRIC_ERROR_IDENTITY_CHECK_NOT_ACTIVE,
        BiometricPrompt.BIOMETRIC_ERROR_NOT_ENABLED_FOR_APPS,
        BiometricPrompt.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> DecisionFailure.Unavailable
        else -> DecisionFailure.Failed
    }
