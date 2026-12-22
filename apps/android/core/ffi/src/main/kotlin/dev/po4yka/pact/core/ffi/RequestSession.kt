// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import kotlinx.collections.immutable.ImmutableList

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

/** The exact user action that each system prompt authorizes. */
public enum class SigningAction(public val management: Boolean = false) {
    Request,
    Approve,
    Decline,
    Revocation(true),
    DeviceProof,
    ManagementProof(true),
    Admission(true),
    Introduction(true),
    Rotation(true),
    TrustUpdate(true),
    TrustPolicy(true),
    RemoteProof,
    RemoteManagement(true),
    Witness(true),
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
     * Signs [message] with the key [kind] for [action]. This call blocks the calling (FFI) thread
     * until the user authorizes one signature in the system prompt [step].
     *
     * @throws DecisionException if the signature fails or the user cancels.
     */
    public fun sign(
        kind: ApprovalKeyKind,
        message: ByteArray,
        action: SigningAction,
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
 * A code that two people compare in person (ADR-038). Both phones show the same [groups] in the
 * same order. [position] is the number of this comparison of [total] comparisons. The code is not
 * secret: it carries no key. The core takes the decision, not the user's eyes alone, so the screen
 * only shows the groups. [deviceName] is the device name that the other phone sent in its offer.
 * Both codes cover it, so a changed name gives different codes.
 */
public data class PairingCode(
    val position: Int,
    val total: Int,
    val groups: ImmutableList<String>,
    val deviceName: String,
)

/** The kind of message that a QR transfer carries. A reader accepts only parts of its kind. */
public enum class QrKind {
    /** The offer of the first pairing exchange. */
    Offer,

    /** The introduction of the second pairing exchange. */
    Introduction,

    /** A request capsule. */
    Capsule,

    /** A reply capsule: the signed answer to a request. */
    Reply,

    /** A set of printed codes for one signed self-revocation. */
    Emergency,
}

/**
 * How many parts of a transfer a [QrReader] has read. [complete] is true when [message] is ready.
 */
public data class QrProgress(val read: Int, val total: Int, val complete: Boolean)

/**
 * The parts of one message for a QR code. The parts have no end: after [total] parts the source
 * gives more parts, so a reader that missed a part can still finish. Call [close] when the screen
 * does not show the code any more.
 */
public interface QrParts : AutoCloseable {
    /** The number of parts that carry the message. */
    public val total: Int

    /**
     * The text of the next part. Each call gives the next part.
     *
     * @throws RequestException if the parts fail.
     */
    public fun next(): String
}

/**
 * The reader of one QR transfer of one [QrKind]. A reader keeps the parts that it accepted. Call
 * [close] when the transfer ends.
 */
public interface QrReader : AutoCloseable {
    /**
     * Reads one scanned text. Returns null when the reader ignores the text: it is not a part of
     * this kind, or it is a part of another transfer, or the reader is full. An ignored text does
     * not change the reader, with one exception: when the last part gives a wrong message, the
     * reader drops all parts and starts again. Read [progress] to see the new count.
     *
     * @throws RequestException if the reader fails for another reason.
     */
    public fun receive(text: String): QrProgress?

    /**
     * The message when the transfer is complete, else null.
     *
     * @throws RequestException if the reader fails. Then call [reset] before the next text.
     */
    public fun message(): ByteArray?

    /**
     * The parts that the reader has now. After the reader starts again, [QrProgress.read] is 0.
     *
     * @throws RequestException if the reader fails.
     */
    public fun progress(): QrProgress

    /**
     * Drops all parts, so the reader can read a new transfer of the same kind. It also makes the
     * reader usable again after a failure of [message]. The "Scan again" path calls it.
     *
     * @throws RequestException if the reader fails.
     */
    public fun reset()
}

/** The animated QR transport of the trial path (ADR-038). No call changes the pairing exchange. */
public interface QrTransport {
    /**
     * The parts of [bytes] for a QR code of [kind]. The call does not change the pairing exchange.
     *
     * @throws RequestException if [bytes] cannot be a message of [kind].
     */
    public fun qrParts(kind: QrKind, bytes: ByteArray): QrParts

    /** A new reader for a QR transfer of [kind]. The call does not change the pairing exchange. */
    public fun qrReader(kind: QrKind): QrReader
}

/**
 * The trial path of one device: it makes requests, opens requests and answers (ADR-038). It signs
 * decisions through [RequestDecider] and carries messages in QR codes through [QrTransport]. Each
 * error ends the operation, and the next call starts a new one.
 */
public interface RequestSession : RequestDecider, QrTransport {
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

    /**
     * The name in the first card of this device. It starts with the name of the system settings,
     * and it has no effect after that card exists.
     */
    public var deviceName: String

    /** The form of [name] that the core keeps, or null when the core does not accept it. */
    public fun normalizedDeviceName(name: String): String?

    /**
     * The first message of a pairing exchange: this device offers its keys. Call it once for an
     * exchange.
     *
     * @throws RequestException if the offer is not possible.
     */
    public suspend fun offer(): ByteArray

    /**
     * Compares the offer of this device with the [peer] offer. A match of the codes that both
     * people see makes the next exchange possible.
     *
     * @throws RequestException with [RequestFailure.Rejected] if the core does not accept [peer].
     */
    public suspend fun compare(peer: ByteArray): PairingCode

    /**
     * The second message of the pairing: this device introduces itself. Call it after [compare].
     *
     * @throws RequestException if the introduction is not possible.
     */
    public suspend fun introduce(): ByteArray

    /**
     * Compares the introduction of this device with the peer [introduction]. Call it once.
     *
     * @throws RequestException with [RequestFailure.Rejected] if the core does not accept
     *   [introduction].
     */
    public suspend fun inspect(introduction: ByteArray): PairingCode

    /**
     * Saves the paired contact on this device only. Call it once, after both codes matched and the
     * user confirmed.
     *
     * @throws RequestException if the pairing does not finish. Nothing is saved then.
     */
    public suspend fun pair()

    /** Ends the session: drops the contact and the operation. */
    public fun lock()
}
