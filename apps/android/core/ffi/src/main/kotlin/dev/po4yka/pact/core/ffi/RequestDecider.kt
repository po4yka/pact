// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import java.time.Instant

/**
 * One system authorization prompt of a decision: [position] of [total] (docs/DESIGN.md §5.2.3). The
 * Rust core gives both numbers.
 */
public data class AuthorizationStep(public val position: Int, public val total: Int)

/** Why a decision has no signed answer (docs/DESIGN.md §5.2.3, §5.6). */
public enum class DecisionFailure {
    /** The system prompt was cancelled, by the user or by the system. */
    Cancelled,

    /** The device did not confirm the identity of the user. */
    Failed,

    /** The system prompt closed after its time limit. */
    Timeout,

    /** Too many attempts locked the authorization of the device. */
    Lockout,

    /** The device cannot authorize the user now, for example it has no screen lock. */
    Unavailable,

    /** The deadline of the request passed before the answer was ready. */
    Expired,

    /** Pact cannot confirm whether the answer was saved. */
    OutcomeUnknown,

    /** Pact had an internal error. */
    Internal,

    /** A remote contact cannot use the request type yet. The core sent no answer. */
    NotOpen,

    /** The biometric key stopped, because the biometrics on this phone changed (ADR-054). */
    BiometricKeyEnded,
}

/** A decision that has no signed answer, for the reason [failure]. */
public class DecisionException(
    public val failure: DecisionFailure,
    /** For [DecisionFailure.NotOpen]: when the request type opens. */
    public val opensAt: Instant? = null,
) : Exception(failure.name)

/**
 * The signed answer of a decision, as opaque bytes for the capsule send (docs/DESIGN.md §5.5).
 * [toString] does not show the bytes.
 */
public class SignedAnswer(bytes: ByteArray, public val decision: Decision) {
    private val value: ByteArray = bytes.copyOf()

    /** A copy of the bytes of the answer. */
    public val bytes: ByteArray
        get() = value.copyOf()

    override fun toString(): String = "SignedAnswer(..)"
}

/**
 * Signs the decision of the addressee in the Rust core (docs/ARCHITECTURE.md §15.5).
 *
 * The screen passes only the operation ID and the selected permitted decision. The Rust core checks
 * both again, asks the native signer for each signature, and checks the deadline after each native
 * return. The implementation shows the system authorization prompts.
 */
public fun interface RequestDecider {
    /**
     * Signs [decision] for the operation [operationId]. Calls [onStep] before each system prompt.
     *
     * @throws DecisionException if the decision has no signed answer.
     */
    public suspend fun decide(
        operationId: OperationId,
        decision: Decision,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer

    /**
     * Approves the operation [operationId] with the ordinary key although the contact stored a
     * biometric key of this phone (ADR-054). The contact sees that.
     *
     * @throws DecisionException if the approval has no signed answer.
     */
    public suspend fun approveWithoutBiometricKey(
        operationId: OperationId,
        onStep: (AuthorizationStep) -> Unit,
    ): SignedAnswer = throw DecisionException(DecisionFailure.Unavailable)
}
