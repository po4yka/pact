// SPDX-License-Identifier: MPL-2.0

public import Foundation
#if DEBUG && canImport(PactTrialRustFFI)
    internal import PactTrialBindings
#endif

/// A contact whose pairing the device has verified.
public struct SavedContact: Sendable, Identifiable, Equatable {
    /// The opaque relationship identifier.
    public let id: Data
    /// The device name from the verified card.
    public let name: String
    /// The device fingerprint.
    public let fingerprint: String
    /// User-selected channel or witness. Nil for an in-person pairing.
    public internal(set) var remote: String?
    /// When this device accepted the remote confirmation.
    public internal(set) var verifiedAt: Date?
    /// Local annotation. Display it separately from the signed name.
    public internal(set) var localAlias: String?
    /// The request types that work with this contact now.
    public var requestKinds: Set<ApprovalIntent> = []
    /// For a remote contact in its wait: the time when more types open.
    public var opensAt: Date?
    /// The biometric key that the pairing stored for this contact (ADR-054).
    public var biometricKey: ContactBiometricKey = .none
}

/// The biometric key of a contact (ADR-054).
public enum ContactBiometricKey: Sendable, Equatable {
    /// The contact reports no biometric key.
    case none
    /// The contact reports a biometric key.
    case reported
    /// The user does not expect the key of this contact any more.
    case notExpected
}

/// Local facts about a request or a device revocation.
public struct JournalRecord: Sendable {
    /// The state committed by the core.
    public enum Status: Sendable {
        case pending, reviewing, approved, declined, cancelled, expired, revoked, invalid
    }

    /// The local journal key when a record supports exact lookup.
    public internal(set) var historyRef: Data? = nil
    /// The pinned relationship.
    public let relationship: Data
    /// The name from the verified card.
    public let device: String
    /// The verified device identifier, also after revocation.
    public let fingerprint: String
    /// Whether the peer sent the request.
    public let incoming: Bool
    /// The local time of receipt or creation.
    public let created: Date
    /// The committed state.
    public let status: Status
    /// The type of request, even after the terms expire.
    public let intent: ApprovalIntent
    /// The terms of a family action, a device change, new details or an opinion, while they are
    /// available.
    public let extra: ApprovalTerms?
    /// The terms that retention rules still allow.
    public let payment: PaymentClaimText?
    /// The original channel or witness retained in the local journal.
    public internal(set) var remote: String?
}

/// A selected contact and its pending or committed data.
public struct ResumedContact: Sendable {
    /// The contact that owns this inbox.
    public let contact: SavedContact
    /// This phone awaits a reply, even if the previous route no longer permits redelivery.
    public let pending: Bool
    /// The original request for redelivery.
    public let outgoing: Data?
    /// A fresh review from the core.
    public let review: ApprovalReview?
    /// The committed response for redelivery.
    public let reply: Data?
}

/// The signed event and the exact saved device shown before confirmation.
public struct RevocationPreview: Sendable, Equatable {
    let event: Data
    let relationship: Data
    /// Name from the verified pairing.
    public let name: String
    /// Full device fingerprint from the same pairing.
    public let fingerprint: String
}

/// Local journal operations that have no arbitrary signing API.
public enum JournalAction: Sendable {
    case list, pair, select(Data), cancel, revoke(Data), remove(Data), clearHistory
    case setAlias(Data, String?)
    /// Stops the expectation of the biometric key of a contact (ADR-054).
    case stopExpectingBiometricKey(Data)
    case createRevocation, previewRevocation(Data), applyRevocation(RevocationPreview)
}

/// The state the core returns after the operation has committed.
public struct JournalSnapshot: Sendable {
    /// All contacts that can still answer.
    public let contacts: [SavedContact]
    /// The device has a card for self-revocation.
    public let hasIdentity: Bool
    /// The permitted history.
    public let records: [JournalRecord]
    /// The current selection when the user opens an inbox.
    public let selected: ResumedContact?
    #if DEBUG
        /// The selected relationship needs a key exchange before it can open.
        public let pausedRelationship: Data?
        /// Local progress without the packet or code.
        public var remoteStage: String = ""
        /// Only hints to open a fresh review, never permission to send.
        public let recoveryTasks: [RecoveryTask]
        /// Every saved device, including blocked devices that are not contacts.
        public var devices: [SavedDevice] = []
    #endif
    /// The signed event for the user to save separately.
    public let revocation: Data?
    /// The verified target of an incoming event. This step does not revoke it.
    public let revocationPreview: RevocationPreview?
}

#if DEBUG
    /// The record of a device on this phone. A blocked device has no permissions.
    public struct SavedDevice: Sendable, Equatable, Identifiable {
        /// The result of the check in the core.
        public enum Removal: Sendable {
            case allowed, revoked, linked, retired
        }

        /// The opaque relationship of the saved pairing.
        public let id: Data
        /// Name from the verified card.
        public let name: String
        /// Full device fingerprint from the same card.
        public let fingerprint: String
        /// The user blocked the device, or it has a signed revocation.
        public let blocked: Bool
        /// Whether the user can remove the record. The core checks it again.
        public let removal: Removal
    }

    /// An unfinished exchange that the core can resume while the journal is open.
    public struct RecoveryTask: Sendable, Equatable {
        /// The next step available for inspection.
        public enum Kind: Sendable {
            case review, awaitReply, resendRequest, resendReply, remotePairing, rotation,
                introduction
        }

        /// Empty for directory-wide operations.
        public let relationship: Data
        /// The task must be rechecked when the user opens it.
        public let kind: Kind
    }

    extension ResumedContact {
        /// Each Rust read can close the time window after selection. A later hint
        /// can discard a saved packet or review, but cannot supply one.
        func checked(against tasks: [RecoveryTask]) -> Self {
            let kind = tasks.first { $0.relationship == contact.id }?.kind
            return Self(
                contact: contact,
                pending: pending && (kind == .resendRequest || kind == .awaitReply),
                outgoing: kind == .resendRequest ? outgoing : nil,
                review: kind == .review ? review : nil,
                reply: kind == .resendReply ? reply : nil
            )
        }
    }

    /// The native side of the authenticated candidate journal.
    public protocol TrialJournal: Sendable {
        /// Reads the current state, or empty bytes on first use.
        func load() throws -> Data
        /// Commits only on an exact match.
        func commit(expected: Data, next: Data) throws
        /// The current boot identifier, with a process fallback.
        func bootID() -> String
        /// Discards the session key after the exchange closes.
        func close()
    }

    /// The two management keys have a separate purpose from the approval keys.
    public protocol TrialManagementSigner: TrialSigner {
        /// Signs the event with the classic management key.
        func managementClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        /// Signs the event with the quantum management key.
        func managementQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
    }

    /// A session that can resume a persistent pairing.
    public protocol SavedTrialEngine: TrialEngine {
        /// The core closes its exchange on each failure. Closes this engine and opens a new one
        /// from the committed journal, without a second unlock. No contact is selected in it.
        func reopened() async throws(TrialFailure) -> any SavedTrialEngine
        /// Signs a contact check or an exact payment with a 24-hour deadline.
        func requestDeferred(_ payment: PaymentDraft?) async throws(TrialFailure) -> Data
        /// Resolves the selected card or validates the family action before signing.
        func previewAction(_ draft: ActionDraft) async throws(TrialFailure) -> ApprovalTerms
        /// Signs only the action the requester reviewed.
        func requestAction(_ terms: ApprovalTerms) async throws(TrialFailure) -> Data
        /// Sends a request of a type with its own draft. The draft has the exact
        /// input of the user.
        func requestTerms(_ draft: ActionDraft, deferred: Bool)
            async throws(TrialFailure) -> Data
        /// The stage of a remote pairing. The read changes nothing, so that an expired invitation
        /// keeps its own message.
        func remoteStage() async throws(TrialFailure) -> String
        /// The exact bytes that the selected contact can still receive, or nothing after the
        /// deadline, a cancellation or a key change.
        func handoff() async throws(TrialFailure) -> Data?
        /// Executes the command on the engine queue.
        func perform(_ action: JournalAction) async throws(TrialFailure) -> JournalSnapshot
        /// Serializes enrollment and archive operations with journal mutations.
        func portable(_ action: PortableAction, deviceName: String) async throws(TrialFailure)
            -> PortableResult
    }

    extension TrialEngines {
        /// Opens an authenticated persistent session off the main thread.
        public static func persistent(
            signer: any TrialManagementSigner,
            journal: any TrialJournal,
            authorizationPrompts: Int
        ) async throws(TrialFailure) -> any SavedTrialEngine {
            #if canImport(PactTrialRustFFI)
                let result = await Task.detached { () -> Result<RustTrialEngine, TrialFailure> in
                    do throws(TrialFailure) {
                        return .success(
                            try RustTrialEngine(
                                signer: signer,
                                authorizationPrompts: authorizationPrompts,
                                journal: journal
                            )
                        )
                    } catch {
                        return .failure(error)
                    }
                }.value
                return try result.get()
            #else
                throw .unavailable
            #endif
        }
    }
#endif

#if DEBUG && canImport(PactTrialRustFFI)
    extension RecoveryTask {
        init(_ value: TrialRecoveryTask) {
            relationship = value.relationshipId
            kind =
                switch value.kind {
                case .review: .review
                case .awaitReply: .awaitReply
                case .resendRequest: .resendRequest
                case .resendReply: .resendReply
                case .remotePairing: .remotePairing
                case .rotation: .rotation
                case .introduction: .introduction
                }
        }
    }
#endif
