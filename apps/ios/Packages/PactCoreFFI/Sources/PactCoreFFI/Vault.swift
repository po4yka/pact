// SPDX-License-Identifier: MPL-2.0

internal import PactCoreBindings

/// A local vault action. The API accepts only inputs for the selected action.
public enum VaultAction: Sendable {
    case create
    case unlock
    case rotateDataKey
    case rotateRecipientSeed
    case verifyRecipientSeed
    case setLabel(String)
    case prepareJournal, cleanJournal
}

/// The immutable values that Rust returns after it verifies the committed vault.
public struct VaultStatus: Equatable, Sendable {
    /// The generation of the current data encryption key.
    public let keyGeneration: UInt64
    /// The label stored in the encrypted vault.
    public let label: String

    /// The generation of the current X-Wing recipient key.
    public let recipientGeneration: UInt64
    /// The former generation retained at the last check. This value grants no use of the key.
    public let retiringGeneration: UInt64?

    /// Nil for a legacy manifest. Only an unlocked session has a view.
    public let journal: [VaultContact]?

    /// The limits and reservations checked by the journal writer.
    public internal(set) var capacity: VaultCapacity?

    /// Creates a verified view model or a sample for a test.
    public init(
        keyGeneration: UInt64,
        label: String,
        recipientGeneration: UInt64,
        retiringGeneration: UInt64?,
        journal: [VaultContact]? = nil
    ) {
        self.recipientGeneration = recipientGeneration
        self.retiringGeneration = retiringGeneration
        self.journal = journal
        self.keyGeneration = keyGeneration
        self.label = label
    }
}

/// A sample of elapsed time during a single device boot.
public struct VaultBootTime: Sendable {
    /// The identifier assigned by the operating system to this boot.
    public let bootID: String
    /// The number of whole milliseconds since boot, including sleep.
    public let elapsedMillis: UInt64

    /// Creates a sample from the local operating system clock.
    public init(bootID: String, elapsedMillis: UInt64) {
        self.bootID = bootID
        self.elapsedMillis = elapsedMillis
    }
}

/// An action that can be offered before authentication.
public enum VaultEntry: Sendable, Equatable {
    case create, resume, unlock
    /// Keys exist without a vault. Only ``PactVault/reset()`` leaves this state.
    case orphaned
}

/// One native handle to a Rust vault session.
public protocol PactVault: AnyObject, Sendable {
    /// Checks file and slot metadata without a prompt.
    func entry() async throws(PactCoreError) -> VaultEntry

    /// Deletes the keys that have no vault, after the user confirms this. It refuses each other state.
    func reset() async throws(PactCoreError)

    /// Completes an action on a background executor. It can show a system prompt.
    func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus

    /// Prepares the local journal in an unlocked session.
    func prepareJournal() async throws(PactCoreError) -> VaultStatus

    /// Invalidates this handle synchronously, including any operation waiting for a prompt.
    func lock() throws(PactCoreError)
}

/// A local restriction is not evidence of the identity of a contact.
public struct VaultContact: Sendable, Equatable {
    /// Current local restriction.
    public enum Access: Sendable, Equatable { case active, suspended, revoked }

    /// The local display label.
    public let label: String
    /// Last committed access for this relationship.
    public let access: Access
    /// The sequence of local access changes.
    public let trustHistory: [Access]
    /// Operations in commit order.
    public let operations: [VaultRecord]
}

/// A committed state for display. It cannot authorize a transfer.
public struct VaultRecord: Sendable, Equatable {
    /// Last committed transition.
    public enum Phase: Sendable, Equatable {
        case awaitingReview, awaitingReply, approved, declined, cancelled, expired, invalidated
    }

    /// True for requests received by this device.
    public let incoming: Bool
    /// The exclusive deadline in Unix seconds.
    public let deadline: UInt64
    /// Guidance from the Rust state machine. No action here can sign a decision.
    public enum Next: Sendable, Equatable {
        case review, waitForReply, retryDelivery, inspect, none, reopenVault, resolveTrust
    }
    /// The safe next step when exchange is available.
    public let next: Next
    /// The entry remains after its sensitive content was removed.
    public let bodiesRemoved: Bool
    /// Saved state on the device.
    public let phase: Phase
}

extension VaultStatus {
    init(_ result: PactCoreBindings.VaultStatus) {
        self.init(
            keyGeneration: result.keyGeneration,
            label: result.label,
            recipientGeneration: result.recipientGeneration,
            retiringGeneration: result.retiringGeneration,
            journal: result.journal?.map(VaultContact.init)
        )
        capacity = result.journalCapacity.map(VaultCapacity.init)
    }
}

extension VaultContact {
    init(_ contact: PactCoreBindings.JournalContact) {
        func access(_ value: PactCoreBindings.JournalAccess) -> Access {
            switch value {
            case .active: .active
            case .suspended: .suspended
            case .revoked: .revoked
            }
        }
        self.init(
            label: contact.label,
            access: access(contact.access),
            trustHistory: contact.trustHistory.map(access),
            operations: contact.operations.map(VaultRecord.init)
        )
    }
}

extension VaultRecord {
    init(_ operation: PactCoreBindings.JournalOperation) {
        let state: Phase =
            switch operation.phase {
            case .awaitingReview: .awaitingReview
            case .awaitingReply: .awaitingReply
            case .approved: .approved
            case .declined: .declined
            case .cancelled: .cancelled
            case .expired: .expired
            case .invalidated: .invalidated
            }
        let next: Next =
            switch operation.nextAction {
            case .review: .review
            case .waitForReply: .waitForReply
            case .retryDelivery: .retryDelivery
            case .inspect: .inspect
            case .none: .none
            case .reopenVault: .reopenVault
            case .resolveTrust: .resolveTrust
            }
        self.init(
            incoming: operation.incoming,
            deadline: operation.deadline,
            next: next,
            bodiesRemoved: operation.bodiesRemoved,
            phase: state
        )
    }
}

/// Counters from the unlocked, verified journal.
public struct VaultCapacity: Equatable, Sendable {
    /// Committed event count.
    public let events: UInt32
    /// Maximum event count.
    public let eventLimit: UInt32
    /// Events reserved for decisions and revocations.
    public let reservedEvents: UInt32
    /// Encoded byte count.
    public let bytes: UInt32
    /// Maximum encoded byte count.
    public let byteLimit: UInt32
    /// Bytes reserved for pending operations.
    public let reservedBytes: UInt32
    /// Bytes eligible for removal.
    public let removableBytes: UInt32
    /// Retention in days.
    public let retentionDays: UInt32
    /// Whether the writer reports capacity pressure.
    public let nearLimit: Bool
}

extension VaultCapacity {
    init(_ value: PactCoreBindings.JournalCapacity) {
        events = value.events
        eventLimit = value.eventLimit
        reservedEvents = value.reservedEvents
        bytes = value.bytes
        byteLimit = value.byteLimit
        reservedBytes = value.reservedBytes
        removableBytes = value.removableBytes
        retentionDays = value.retentionDays
        nearLimit = value.nearLimit
    }
}
