// SPDX-License-Identifier: MPL-2.0

public import Foundation
#if DEBUG && canImport(PactTrialRustFFI)
    internal import PactTrialBindings
#endif

/// What the user selects before a pairing in person (ADR-049). The phones cannot find this out: a
/// peer can copy the identity value of another person.
public enum PairingChoice: Sendable, Equatable {
    /// The person is not in the contact list.
    case newContact
    /// The person has a new phone. The core blocks the earlier one at the end.
    case replaceContact(Data)
    /// The same phone gets a new relationship. The earlier one ends.
    case changeRelationship(Data)
}

/// The step of a pairing that the core saved.
public enum PairingStage: Sendable, Equatable {
    /// Show the code of this phone, then scan the code of the other phone.
    case offer
    /// Show the permissions and wait for the confirmation of the user.
    case review
    /// Show the signed messages, then scan the answer of the other phone.
    case confirmation
    /// The other phone is verified. The user must confirm one more time.
    case finish
    /// The contact is saved. The phone that started shows the last code.
    case complete
}

/// One type of request that the pairing permits.
public struct PairingPermission: Sendable, Equatable {
    /// The type of the request.
    public let intent: ApprovalIntent
    /// Whether the answer can come later.
    public let deferred: Bool

    /// Creates a permission.
    public init(intent: ApprovalIntent, deferred: Bool) {
        self.intent = intent
        self.deferred = deferred
    }
}

/// The biometric key of the other phone in a pairing (ADR-054).
public enum PairingKeyNote: Sendable, Equatable {
    /// A new contact reports a biometric key.
    case reported
    /// A stored contact has a new biometric key.
    case new
    /// A stored contact reports no biometric key any more.
    case removed
}

/// An unfinished pairing in person as the core saved it.
public struct PairingProgress: Sendable, Equatable {
    /// The number of codes that the two phones show in turn.
    public static let codes = 5

    /// Whether this phone shows the first code.
    public let initiator: Bool
    /// The current step.
    public let stage: PairingStage
    /// The bytes of the code to show. Empty in a step without a code.
    public let packet: Data
    /// The name in the offer of the other phone.
    public let peerName: String?
    /// Whether signatures cover this name.
    public let peerVerified: Bool
    /// The name of the contact whose earlier relationship ends.
    public let replacedName: String?
    /// Whether the core blocks the earlier phone of that contact.
    public let blocksReplaced: Bool
    /// The permitted requests. Empty until this phone knows them.
    public let permissions: [PairingPermission]
    /// The number of system prompts of the next confirmation.
    public let prompts: Int
    /// The saved contact in the last step.
    public let contact: SavedContact?
    /// What this pairing changes for the biometric key of the other phone (ADR-054).
    public let keyNote: PairingKeyNote?

    /// Creates the state of a pairing.
    public init(
        initiator: Bool,
        stage: PairingStage,
        packet: Data = Data(),
        peerName: String? = nil,
        peerVerified: Bool = false,
        replacedName: String? = nil,
        blocksReplaced: Bool = false,
        permissions: [PairingPermission] = [],
        prompts: Int = 0,
        contact: SavedContact? = nil,
        keyNote: PairingKeyNote? = nil
    ) {
        self.initiator = initiator
        self.stage = stage
        self.packet = packet
        self.peerName = peerName
        self.peerVerified = peerVerified
        self.replacedName = replacedName
        self.blocksReplaced = blocksReplaced
        self.permissions = permissions
        self.prompts = prompts
        self.contact = contact
        self.keyNote = keyNote
    }

    /// The number of the code that this phone shows now, from 1.
    public var shownCode: Int? {
        switch stage {
        case .offer: initiator ? 1 : 2
        case .confirmation: initiator ? 3 : 4
        case .complete: initiator ? 5 : nil
        case .review, .finish: nil
        }
    }
}

#if DEBUG && canImport(PactTrialRustFFI)
    extension TrialPairingChoice {
        init(_ choice: PairingChoice) {
            switch choice {
            case .newContact: self = .newContact
            case .replaceContact(let id): self = .replaceContact(relationshipId: id)
            case .changeRelationship(let id): self = .changeRelationship(relationshipId: id)
            }
        }
    }

    extension PairingStage {
        init(_ stage: TrialPairingStage) {
            switch stage {
            case .offer: self = .offer
            case .review: self = .review
            case .confirmation: self = .confirmation
            case .finish: self = .finish
            case .complete: self = .complete
            }
        }
    }

    extension PairingKeyNote {
        init(_ note: TrialKeyNote) {
            switch note {
            case .reported: self = .reported
            case .new: self = .new
            case .removed: self = .removed
            }
        }
    }

    extension PairingProgress {
        init(_ value: TrialPairing) {
            self.init(
                initiator: value.initiator,
                stage: PairingStage(value.stage),
                packet: value.packet,
                peerName: value.peerName,
                peerVerified: value.peerVerified,
                replacedName: value.replacedName,
                blocksReplaced: value.blocksReplaced,
                permissions: value.permissions.map {
                    PairingPermission(intent: ApprovalIntent($0.kind), deferred: $0.deferred)
                },
                prompts: Int(value.prompts),
                contact: value.contact.map(SavedContact.init),
                keyNote: value.biometricNote.map(PairingKeyNote.init)
            )
        }
    }
#endif
