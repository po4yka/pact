// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// Candidate of ADR-038, for debug and trial builds only. Why a call of
    /// the trial path failed. Each failure of a call ends the session.
    public enum TrialFailure: Error, Sendable, Equatable {
        /// The core rejected the input.
        case rejected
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
    }

    /// Candidate of ADR-038. One comparison code of the pairing.
    public struct TrialComparisonCode: Sendable, Equatable {
        /// The number of this code, from 1.
        public let position: Int
        /// The number of codes.
        public let total: Int
        /// The groups of digits that the user compares.
        public let groups: [String]
        /// The device name in the offer of the peer.
        public let deviceName: String

        /// Creates a code.
        public init(position: Int, total: Int, groups: [String], deviceName: String) {
            self.position = position
            self.total = total
            self.groups = groups
            self.deviceName = deviceName
        }
    }

    /// Candidate of ADR-038. The device name of the pairing offer.
    public enum TrialDeviceName {
        /// The name when the system gives none that the core accepts.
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
    /// session: one paired contact and one operation at a time, only in
    /// memory. Each call runs on the worker thread of the engine.
    public protocol TrialEngine: AnyObject, Sendable {
        /// The first pairing message of this device, with `deviceName` in
        /// the normal form of ``TrialDeviceName/normalized(_:)``.
        func offer(deviceName: String) async throws(TrialFailure) -> Data
        /// Reads the offer of the peer and gives the first code.
        func compare(peer: Data) async throws(TrialFailure) -> TrialComparisonCode
        /// The second pairing message of this device.
        func introduce() async throws(TrialFailure) -> Data
        /// Reads the introduction of the peer and gives the second code.
        func inspect(introduction: Data) async throws(TrialFailure) -> TrialComparisonCode
        /// Pairs, after the user confirmed both codes.
        func pair() async throws(TrialFailure)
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

        /// Makes a session. `authorizationPrompts` is 1 or 2.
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
