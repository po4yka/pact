// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.app.Activity
import dev.po4yka.pact.core.ffi.ApprovalKeyKind
import dev.po4yka.pact.core.ffi.ApprovalPublicKeys
import dev.po4yka.pact.core.ffi.ApprovalSigner
import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.platform.ApprovalKeyStore
import dev.po4yka.pact.core.platform.PromptHost
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature
import kotlinx.coroutines.runBlocking

/** Shows the system prompt of one signature and returns when the user authorized it. */
internal fun interface PromptAuthorizer {
    /** Blocks the calling thread until the user authorizes [signature]. */
    fun authorize(
        activity: Activity,
        signature: Signature,
        decision: Decision,
        step: AuthorizationStep,
    )
}

/**
 * The native signer of the trial path. It signs with the Keystore keys of [keyStore], after the
 * user authorized each signature in the system prompt of [AuthorizationPrompt].
 *
 * The Rust core calls [sign] on its own (FFI) thread, never on the main thread. The call blocks
 * until the prompt ends. Without a resumed activity there is no prompt, and the signature does not
 * start.
 */
class PromptApprovalSigner
internal constructor(
    private val keyStore: ApprovalKeyStore,
    private val host: PromptHost,
    private val authorizer: PromptAuthorizer,
) : ApprovalSigner {
    /** Makes a signer that shows the prompts of [AuthorizationPrompt] on the activity of [host]. */
    constructor(
        keyStore: ApprovalKeyStore,
        host: PromptHost,
    ) : this(
        keyStore,
        host,
        { activity, signature, decision, step ->
            runBlocking { AuthorizationPrompt(activity).authorize(signature, decision, step) }
        },
    )

    override fun approvalKeys(): ApprovalPublicKeys = keyStore.approvalKeys()

    override fun managementKeys(): ApprovalPublicKeys = keyStore.managementKeys()

    override fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        decision: Decision,
        step: AuthorizationStep,
    ): ByteArray {
        val activity =
            host.foregroundActivity() ?: throw DecisionException(DecisionFailure.Cancelled)
        val copy = message.copyOf()
        try {
            return signAuthorized(activity, kind, copy, decision, step)
        } finally {
            copy.fill(0)
        }
    }

    @Suppress("SwallowedException")
    private fun signAuthorized(
        activity: Activity,
        kind: ApprovalKeyKind,
        message: ByteArray,
        decision: Decision,
        step: AuthorizationStep,
    ): ByteArray =
        try {
            val signature = keyStore.signature(kind)
            authorizer.authorize(activity, signature, decision, step)
            signature.update(message)
            signature.sign()
        } catch (failure: GeneralSecurityException) {
            throw DecisionException(DecisionFailure.Unavailable)
        } catch (failure: ProviderException) {
            throw DecisionException(DecisionFailure.Unavailable)
        }
}
