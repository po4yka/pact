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
    private val prompt: suspend (Activity, Signature, SigningAction, AuthorizationStep) -> Unit =
        { activity, signature, action, step ->
            AuthorizationPrompt(activity).authorize(signature, action, step)
        },
) : PromptAuthorizer {
    private val active = AtomicReference<Job?>(null)

    override fun authorize(
        activity: Activity,
        signature: Signature,
        action: SigningAction,
        step: AuthorizationStep,
    ) {
        runBlocking {
            val job = coroutineContext[Job]
            active.set(job)
            try {
                if (isRetired()) job?.cancel()
                prompt(activity, signature, action, step)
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
 * The native signer of the trial path. It signs with the Keystore keys of [keyStore], after the
 * user authorized each signature in the system prompt of [AuthorizationPrompt].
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
    ) : this(keyStore, host, BlockingAuthorizer(retired::get), retired)

    internal constructor(
        keyStore: ApprovalKeyStore,
        host: PromptHost,
        authorizer: PromptAuthorizer,
    ) : this(keyStore, host, authorizer, AtomicBoolean(false))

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

    override fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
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
            return signAuthorized(activity, kind, copy, action, step)
        } finally {
            copy.fill(0)
        }
    }

    @Suppress("SwallowedException")
    private fun signAuthorized(
        activity: Activity,
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
        step: AuthorizationStep,
    ): ByteArray =
        try {
            val signature =
                keyStore.signature(kind, management = action == SigningAction.Revocation)
            authorizer.authorize(activity, signature, action, step)
            signature.update(message)
            signature.sign()
        } catch (failure: GeneralSecurityException) {
            throw DecisionException(DecisionFailure.Unavailable)
        } catch (failure: ProviderException) {
            throw DecisionException(DecisionFailure.Unavailable)
        } catch (cancelled: CancellationException) {
            throw DecisionException(DecisionFailure.Cancelled)
        }
}

private const val FIRST_STEP: Int = 1
