// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.ApprovalPublicKeys
import dev.po4yka.pact.core.ffi.ApprovalSigner
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.SigningAction
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.BiometricKeyEndedException
import dev.po4yka.pact.core.platform.BiometricKeyState
import dev.po4yka.pact.core.platform.BiometricKeyStore
import dev.po4yka.pact.core.platform.PromptHost
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking

/** Shows the system prompt of one signature and returns when the user authorized it. */
internal fun interface PromptAuthorizer {
    /** Blocks the calling thread until the user authorizes [signature]. */
    fun authorize(
        activity: Activity,
        signature: Signature,
        action: SigningAction,
        step: AuthorizationStep,
        biometricOnly: Boolean,
    )

    /** Cancels the prompt that [authorize] shows now, if there is one. */
    fun cancel() = Unit
}

/**
 * The authorizer of [AuthorizationPrompt] (or of [prompt]). It blocks in `runBlocking` and keeps
 * the job of the active call, so [cancel] ends the prompt and the blocked thread returns.
 * [isRetired] closes the race of a [cancel] that comes before the job exists.
 */
internal class BlockingAuthorizer(
    private val isRetired: () -> Boolean,
    host: PromptHost? = null,
    private val prompt:
        suspend (Activity, Signature, SigningAction, AuthorizationStep, Boolean) -> Unit =
        { activity, signature, action, step, biometricOnly ->
            AuthorizationPrompt(activity, host).authorize(signature, action, step, biometricOnly)
        },
) : PromptAuthorizer {
    private val active = AtomicReference<Job?>(null)

    override fun authorize(
        activity: Activity,
        signature: Signature,
        action: SigningAction,
        step: AuthorizationStep,
        biometricOnly: Boolean,
    ) {
        runBlocking {
            val job = coroutineContext[Job]
            active.set(job)
            try {
                if (isRetired()) job?.cancel()
                prompt(activity, signature, action, step, biometricOnly)
            } finally {
                active.set(null)
            }
        }
    }

    override fun cancel() {
        active.get()?.cancel()
    }
}

/**
 * The native signer of the trial path. It signs with the Keystore keys of [keyStore], or with the
 * biometric key of [biometric] (ADR-054), after the user authorized each signature in the system
 * prompt of [AuthorizationPrompt].
 *
 * The Rust core calls [sign] on its own (FFI) thread, never on the main thread. The call blocks
 * until the prompt ends. Without a resumed activity there is no prompt, and the signature does not
 * start.
 *
 * [retire] cancels the active prompt, so the blocked thread returns with
 * `DecisionException(Cancelled)`. After [retire], a signature of a later step of a action fails
 * with `Cancelled` at once. A signature of the first step starts a new action, and it ends the
 * retirement: the session is in use again.
 */
class PromptApprovalSigner
internal constructor(
    private val keyStore: ApprovalKeyStore,
    private val host: PromptHost,
    private val authorizer: PromptAuthorizer,
    private val retired: AtomicBoolean,
    private val biometric: BiometricKeyStore,
) : ApprovalSigner {
    /** Makes a signer that shows the prompts of [AuthorizationPrompt] on the activity of [host]. */
    constructor(
        keyStore: ApprovalKeyStore,
        host: PromptHost,
    ) : this(keyStore, host, AtomicBoolean(false))

    private constructor(
        keyStore: ApprovalKeyStore,
        host: PromptHost,
        retired: AtomicBoolean,
    ) : this(keyStore, host, BlockingAuthorizer(retired::get, host), retired, BiometricKeyStore())

    internal constructor(
        keyStore: ApprovalKeyStore,
        host: PromptHost,
        authorizer: PromptAuthorizer,
        biometric: BiometricKeyStore = BiometricKeyStore(),
    ) : this(keyStore, host, authorizer, AtomicBoolean(false), biometric)

    /**
     * Cancels the active prompt, if there is one. The host calls it when the app locks, before the
     * session ends. The call is safe on each thread.
     */
    fun retire() {
        retired.set(true)
        authorizer.cancel()
    }

    override fun approvalKeys(): ApprovalPublicKeys = keyStore.approvalKeys()

    override fun managementKeys(): ApprovalPublicKeys = keyStore.managementKeys()

    override fun biometricKeyEnded(): Boolean = biometric.state() == BiometricKeyState.Ended

    override fun biometricKeys(): ApprovalPublicKeys? =
        when (biometric.state()) {
            BiometricKeyState.Ready -> biometric.publicKeys()
            BiometricKeyState.Absent,
            BiometricKeyState.Ended -> null
        }

    override fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
    ): ByteArray =
        signWithPrompt(message, action, step, biometricOnly = false) {
            keyStore.signature(kind, management = action.management)
        }

    override fun signBiometric(
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
    ): ByteArray =
        signWithPrompt(message, action, step, biometricOnly = true) {
            biometric.signature(kind)
        }

    private fun signWithPrompt(
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
        biometricOnly: Boolean,
        key: () -> Signature,
    ): ByteArray {
        if (step.position == FIRST_STEP) {
            retired.set(false)
        } else if (retired.get()) {
            throw DecisionException(DecisionFailure.Cancelled)
        }
        val activity =
            host.foregroundActivity() ?: throw DecisionException(DecisionFailure.Cancelled)
        val copy = message.copyOf()
        try {
            return signAuthorized(key, copy) {
                authorizer.authorize(activity, it, action, step, biometricOnly)
            }
        } finally {
            copy.fill(0)
        }
    }

    @Suppress("SwallowedException")
    private fun signAuthorized(
        key: () -> Signature,
        message: ByteArray,
        authorize: (Signature) -> Unit,
    ): ByteArray =
        try {
            val signature = key()
            authorize(signature)
            signature.update(message)
            signature.sign()
        } catch (failure: BiometricKeyEndedException) {
            throw DecisionException(DecisionFailure.BiometricKeyEnded)
        } catch (failure: GeneralSecurityException) {
            throw DecisionException(DecisionFailure.Unavailable)
        } catch (failure: ProviderException) {
            throw DecisionException(DecisionFailure.Unavailable)
        } catch (cancelled: CancellationException) {
            throw DecisionException(DecisionFailure.Cancelled)
        }
}

private const val FIRST_STEP: Int = 1
