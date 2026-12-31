// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// Candidate of ADR-038, for debug and trial builds only. Why a call of
    /// the trial path failed. Each failure of a call ends the session.
    public enum TrialFailure: Error, Sendable, Equatable {
        /// The core rejected the input.
        case rejected
        /// A remote contact cannot use this request type before the date. The
        /// core made no answer.
        case notOpen(Date)
        /// The operation is not open, or a different decision was committed.
        case stale
        /// The trial path cannot do this, or the device cannot give a key.
        case unavailable
        /// The user cancelled a prompt, or the session ended during the call.
        case cancelled
        /// An internal failure.
        case internalFailure
        /// The core cannot tell whether the answer was made.
        case outcomeUnknown
    }

    /// Candidate of ADR-038. The public keys of one signing identity: the
    /// uncompressed SEC1 point of a P-256 key (65 bytes) and an ML-DSA-87
    /// key (2592 bytes).
    public struct TrialKeys: Sendable, Equatable {
        /// The SEC1 point of the P-256 key.
        public let classic: Data
        /// The encoded ML-DSA-87 key.
        public let quantum: Data

        /// Creates the public keys.
        public init(classic: Data, quantum: Data) {
            self.classic = classic
            self.quantum = quantum
        }
    }

    /// Candidate of ADR-038. The native side of the trial path. It holds
    /// the private keys; the core never sees them. The core calls it on
    /// the worker thread of the engine, and a call can block while the
    /// system shows an authorization prompt.
    public protocol TrialSigner: Sendable {
        /// The public approval keys of this device.
        func approvalKeys() throws(TrialFailure) -> TrialKeys
        /// The public management keys of this device. They differ from the
        /// approval keys.
        func managementKeys() throws(TrialFailure) -> TrialKeys
        /// A DER ECDSA signature of `message` with the classic approval key.
        func signClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data
        /// An ML-DSA-87 signature of `message` with the quantum approval key.
        func signQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data
        /// The public keys of the biometric key of ADR-054, or `nil` when the user did not turn it
        /// on or it ended.
        func biometricKeys() throws(TrialFailure) -> TrialKeys?
        /// Why this device has no biometric key of ADR-054 that can sign.
        func biometricKeyProblem() -> BiometricKeyProblem
        /// A DER ECDSA signature of `message` with the classic biometric key.
        func signBiometricClassic(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        /// An ML-DSA-87 signature of `message` with the quantum biometric key.
        func signBiometricQuantum(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
    }

    /// Candidate of ADR-038. The device name of the pairing offer.
    public enum TrialDeviceName {
        /// The name when the user gives none.
        public static let fallback = "iPhone"

        /// The normal form of `raw` that the core accepts in an offer: one
        /// space for each run of white space, no white space at the ends, at
        /// most 64 UTF-8 bytes. `nil` for a name with a control or invisible
        /// character, and for a build without the trial path.
        public static func normalized(_ raw: String) -> String? {
            #if canImport(PactTrialRustFFI)
                RustTrialEngine.normalizedDeviceName(raw)
            #else
                nil
            #endif
        }
    }

    /// Candidate of ADR-038, for debug and trial builds only. One trial
    /// session: one selected contact and one operation at a time. Each call
    /// runs on the worker thread of the engine.
    public protocol TrialEngine: AnyObject, Sendable {
        /// The saved step of an unfinished pairing in person (ADR-049), or `nil`.
        func currentPairing() async throws(TrialFailure) -> PairingProgress?
        /// Starts a pairing and shows the first code. `deviceName` has the normal form of
        /// ``TrialDeviceName/normalized(_:)``. Only the first card of this device uses it.
        func startPairing(deviceName: String, choice: PairingChoice) async throws(TrialFailure)
            -> PairingProgress
        /// Reads the first code of the other phone and shows the second one.
        func joinPairing(deviceName: String, choice: PairingChoice, packet: Data)
            async throws(TrialFailure) -> PairingProgress
        /// Reads the next code of the other phone. A wrong code does not change the saved step.
        func receivePairing(_ packet: Data) async throws(TrialFailure) -> PairingProgress
        /// Signs the messages of this step after the confirmation of the user.
        func confirmPairing() async throws(TrialFailure) -> PairingProgress
        /// Drops an unfinished pairing, or the last code of a finished one.
        func closePairing() async throws(TrialFailure)
        /// True when the session has a paired contact.
        func hasContact() async -> Bool
        /// Signs a contact check for the contact.
        func requestContactCheck() async throws(TrialFailure) -> Data
        /// Validates and formats the exact input in Rust.
        func preview(_ draft: PaymentDraft) async throws(TrialFailure) -> PaymentClaimText
        /// Signs and commits the payment request.
        func requestPayment(_ draft: PaymentDraft) async throws(TrialFailure) -> Data
        /// Opens a request of the contact for the review of the user.
        func review(capsule: Data) async throws(TrialFailure) -> ApprovalReview
        /// Signs the decision of the user and gives the answer.
        func decide(_ operation: OperationID, decision: ApprovalDecision) async throws(TrialFailure)
            -> Data
        /// Approves with the ordinary key although the contact stored a biometric key of this
        /// device. The contact sees that (ADR-054).
        func approveWithoutBiometricKey(_ operation: OperationID) async throws(TrialFailure) -> Data
        /// Reads the answer of the contact.
        func accept(reply: Data) async throws(TrialFailure) -> ApprovalOutcome
        /// Ends the session at once, also during a call. Later calls fail
        /// with ``TrialFailure/cancelled``.
        func lock()
    }

    /// Candidate of ADR-038. Makes trial sessions.
    public enum TrialEngines {
        /// True when this build has the trial path: a debug build with the
        /// trial XCFramework (`build-xcframework.sh --trial`).
        public static var isCompiled: Bool {
            #if canImport(PactTrialRustFFI)
                true
            #else
                false
            #endif
        }

        /// Makes a session with a journal only in memory. `authorizationPrompts` is 1 or 2.
        public static func make(
            signer: any TrialSigner,
            authorizationPrompts: Int
        ) throws(TrialFailure) -> any TrialEngine {
            #if canImport(PactTrialRustFFI)
                try RustTrialEngine(signer: signer, authorizationPrompts: authorizationPrompts)
            #else
                throw .unavailable
            #endif
        }
    }
#endif
