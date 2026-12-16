// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

/**
 * The public keys of one signing key pair of the device: a classic key and a quantum key. The class
 * keeps its own copy of the bytes. [toString] does not show them.
 */
public class ApprovalPublicKeys(classic: ByteArray, quantum: ByteArray) {
    private val classicValue: ByteArray = classic.copyOf()
    private val quantumValue: ByteArray = quantum.copyOf()

    /** A copy of the P-256 key as an uncompressed SEC1 point (65 bytes). */
    public val classic: ByteArray
        get() = classicValue.copyOf()

    /** A copy of the ML-DSA-87 key (2592 bytes). */
    public val quantum: ByteArray
        get() = quantumValue.copyOf()

    override fun toString(): String = "ApprovalPublicKeys(..)"
}

/** The kind of a signing key of the device. */
public enum class ApprovalKeyKind {
    /** The ECDSA P-256 key. */
    Classic,

    /** The ML-DSA-87 key. */
    Quantum,
}

/**
 * The native signer of a request session. It owns the device keys and shows the system
 * authorization prompts.
 */
public interface ApprovalSigner {
    /**
     * The public approval keys of the device.
     *
     * @throws DecisionException with [DecisionFailure.Unavailable] if the device cannot give them.
     */
    public fun approvalKeys(): ApprovalPublicKeys

    /**
     * The public management keys of the device. They differ from the approval keys.
     *
     * @throws DecisionException with [DecisionFailure.Unavailable] if the device cannot give them.
     */
    public fun managementKeys(): ApprovalPublicKeys

    /**
     * Signs [message] with the key [kind] of [decision]. This call blocks the calling (FFI) thread
     * until the user authorizes one signature in the system prompt [step].
     *
     * @throws DecisionException if the signature fails or the user cancels.
     */
    public fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        decision: Decision,
        step: AuthorizationStep,
    ): ByteArray
}

/** Why a request call has no result. */
public enum class RequestFailure {
    /** The Rust core rejected the input. */
    Rejected,

    /** The call came out of order, or the deadline passed. */
    Stale,

    /** The device cannot do the call now. */
    Unavailable,

    /** The user or the system cancelled the call. */
    Cancelled,

    /** Pact cannot confirm whether the call changed the state. */
    OutcomeUnknown,

    /** Pact had an internal error. */
    Internal,
}

/** A request call that has no result, for the reason [failure]. */
public class RequestException(public val failure: RequestFailure) : Exception(failure.name)

/**
 * The trial path of one device: it makes requests, opens requests and answers (ADR-038). It signs
 * decisions through [RequestDecider]. Each error ends the operation, and the next call starts a new
 * one.
 */
public interface RequestSession : RequestDecider {
    /** The device ID of the paired contact, or null when the session has no contact. */
    public suspend fun contact(): String?

    /**
     * A new contact-check request capsule for the paired contact.
     *
     * @throws RequestException if the request is not possible.
     */
    public suspend fun request(): ByteArray

    /**
     * Opens a received request capsule.
     *
     * @throws RequestException if the capsule does not open.
     */
    public suspend fun review(capsule: ByteArray): PreparedRequest

    /**
     * Opens the answer to the request of this device.
     *
     * @throws RequestException if the answer does not open.
     */
    public suspend fun accept(reply: ByteArray): ResponseResult

    /** Ends the session: drops the contact and the operation. */
    public fun lock()
}
