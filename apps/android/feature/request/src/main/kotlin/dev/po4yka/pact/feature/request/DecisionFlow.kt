// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import dev.po4yka.pact.core.ffi.AuthorizationStep
import dev.po4yka.pact.core.ffi.BiometricUse
import dev.po4yka.pact.core.ffi.Decision
import dev.po4yka.pact.core.ffi.DecisionException
import dev.po4yka.pact.core.ffi.DecisionFailure
import dev.po4yka.pact.core.ffi.PreparedRequest
import dev.po4yka.pact.core.ffi.RequestDecider
import dev.po4yka.pact.core.ffi.SignedAnswer
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The state of a decision on one request (docs/DESIGN.md §5.2, §5.2.3). */
sealed interface DecisionState {
    /** The review screen shows the request. */
    data object Reviewing : DecisionState

    /** The confirmation step of an approval shows the terms again. */
    data object Confirming : DecisionState

    /** The confirmation step of an approval with the ordinary key, which says that (ADR-054). */
    data object ConfirmingWithoutBiometricKey : DecisionState

    /** The deadline passed before the user started a decision. */
    data object Expired : DecisionState

    /** The system prompts run. [step] is null until the Rust core asks for the first prompt. */
    data class Authorizing(val decision: Decision, val step: AuthorizationStep?) : DecisionState

    /** The Rust core signed the answer. */
    data class Signed(val answer: SignedAnswer) : DecisionState

    /** The decision has no signed answer, for the reason [failure]. */
    data class Failed(val failure: DecisionFailure, val opensAt: Instant? = null) : DecisionState
}

/**
 * The steps of a decision on [request]: the review, the confirmation step of an approval, the
 * system prompts, and the signed answer or the failure.
 *
 * An approval has one confirmation step. Each other decision goes to the system prompts directly
 * (docs/DESIGN.md §5.2). The flow passes only the operation ID and a permitted decision to
 * [decider]. An error that is not a [DecisionException] ends the flow as an internal failure, so
 * the screen never stays on the wait. After a failure the Rust core has ended the operation: the
 * host prepares the request again for a new review. It takes no protocol decision: the Rust core
 * checks the decision and the deadline again. No timer selects a decision.
 *
 * The biometric key of ADR-054 signs an approval when the contact stored it. The separate action
 * with the ordinary key is there only when the biometric key cannot sign, or [biometricFailed] says
 * that it gave no signature for this request.
 */
class DecisionFlow(
    private val request: PreparedRequest,
    private val decider: RequestDecider,
    private val scope: CoroutineScope,
    biometricFailed: Boolean = false,
) {
    /** Whether the user can approve with the ordinary key instead of the biometric key. */
    val offersOrdinaryKey: Boolean =
        Decision.Approve in request.permittedDecisions &&
            (request.biometricKey is BiometricUse.Unusable ||
                (biometricFailed && request.biometricKey == BiometricUse.Ready))

    /** True after an approval with the biometric key gave no signature. */
    var keyGaveNoSignature: Boolean = false
        private set

    private val mutableState = MutableStateFlow<DecisionState>(DecisionState.Reviewing)

    /** The current state. */
    val state: StateFlow<DecisionState> = mutableState.asStateFlow()

    /** Selects [decision] on the review screen. A decision that is not permitted does nothing. */
    fun select(decision: Decision) {
        if (decision !in request.permittedDecisions) return
        if (decision == Decision.Approve && request.biometricKey is BiometricUse.Unusable) return
        if (decision == Decision.Approve) {
            mutableState.update {
                if (it == DecisionState.Reviewing) DecisionState.Confirming else it
            }
        } else {
            sign(decision, from = DecisionState.Reviewing)
        }
    }

    /** Selects the approval with the ordinary key, if the flow offers it. */
    fun selectOrdinary() {
        if (!offersOrdinaryKey) return
        mutableState.update {
            if (it == DecisionState.Reviewing) DecisionState.ConfirmingWithoutBiometricKey else it
        }
    }

    /** Only an idle review can expire here. Rust checks a decision already in progress. */
    internal fun expire() {
        mutableState.update {
            if (it == DecisionState.Reviewing || it.confirming) {
                DecisionState.Expired
            } else it
        }
    }

    /** The approve action of the confirmation step. */
    fun confirm() {
        val step = mutableState.value
        if (step.confirming) sign(Decision.Approve, from = step)
    }

    /** "Cancel" of the confirmation step: back to the review, with no decision. */
    fun cancelConfirmation() {
        mutableState.update { if (it.confirming) DecisionState.Reviewing else it }
    }

    private suspend fun answer(
        from: DecisionState,
        decision: Decision,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer =
        if (from == DecisionState.ConfirmingWithoutBiometricKey) {
            decider.approveWithoutBiometricKey(request.operationId, onStep)
        } else {
            decider.decide(request.operationId, decision, onStep)
        }

    /** Remembers an approval that the biometric key did not sign. */
    private fun noteFailure(from: DecisionState, failure: DecisionFailure) {
        if (from == DecisionState.Confirming && request.biometricKey == BiometricUse.Ready) {
            keyGaveNoSignature = failure.stopsTheKey
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun sign(decision: Decision, from: DecisionState) {
        if (!mutableState.compareAndSet(from, DecisionState.Authorizing(decision, null))) return
        val onStep: (AuthorizationStep) -> Unit = { step ->
            mutableState.update {
                if (it is DecisionState.Authorizing) it.copy(step = step) else it
            }
        }
        scope.launch {
            val end =
                try {
                    DecisionState.Signed(answer(from, decision, onStep))
                } catch (failure: DecisionException) {
                    noteFailure(from, failure.failure)
                    DecisionState.Failed(failure.failure, failure.opensAt)
                } catch (cancelled: CancellationException) {
                    mutableState.value = DecisionState.Failed(DecisionFailure.Cancelled)
                    throw cancelled
                } catch (unexpected: Exception) {
                    DecisionState.Failed(DecisionFailure.Internal)
                }
            mutableState.value = end
        }
    }
}

/** One of the two confirmation steps of an approval. */
val DecisionState.confirming: Boolean
    get() = this == DecisionState.Confirming || this == DecisionState.ConfirmingWithoutBiometricKey

/** A failure of the prompt or of the key, not of the request or of its deadline. */
internal val DecisionFailure.stopsTheKey: Boolean
    get() =
        this == DecisionFailure.Cancelled ||
            this == DecisionFailure.Failed ||
            this == DecisionFailure.Timeout ||
            this == DecisionFailure.Lockout ||
            this == DecisionFailure.Unavailable ||
            this == DecisionFailure.BiometricKeyEnded
