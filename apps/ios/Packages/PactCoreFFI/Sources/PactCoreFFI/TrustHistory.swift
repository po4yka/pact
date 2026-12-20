// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// A signed device link or policy update kept for offline delivery.
    public struct TrustEvent: Sendable {
        /// The change applies only to the linked phone.
        public enum Permission: String, Sendable { case linked, checks, full, revoked }
        /// Version two is the accepted link.
        public let version: UInt64
        /// The signed restriction.
        public let permission: Permission
        /// The verified bytes. Empty when this phone cannot export the event.
        public let packet: Data
    }

    /// A relationship and its signed history, limited to local evidence.
    public struct TrustHistory: Sendable {
        /// The core evaluates the version and the previous state.
        public enum Status: String, Sendable {
            case current, older, missing, conflict, rollback, blocked
        }
        /// The only device that can sign a new policy.
        public let primaryID: String
        /// The signed name of the managing phone.
        public let primaryName: String
        /// The affected phone.
        public let secondaryID: String
        /// The name on the affected card.
        public let secondaryName: String
        /// True when this phone can change the policy.
        public let canManage: Bool
        /// Only revocation remains available to the managing phone.
        public let revocationOnly: Bool
        /// True when the policy affects this phone.
        public let localSecondary: Bool
        /// The result of the local assessment.
        public let status: Status
        /// The last contiguous version. Inspection includes the proposed change.
        public let version: UInt64
        /// Inspection appends the incoming event after the stored events.
        public let events: [TrustEvent]
    }
#endif

#if DEBUG && canImport(PactTrialRustFFI)
    import PactTrialBindings

    extension TrustHistory {
        init(_ value: TrialTrustHistory) throws {
            guard let known = Status(rawValue: value.status) else { throw TrialError.Rejected }
            primaryID = value.primaryId
            primaryName = value.primaryName
            secondaryID = value.secondaryId
            secondaryName = value.secondaryName
            canManage = value.canManage
            revocationOnly = value.revocationOnly
            localSecondary = value.localSecondary
            status = known
            version = value.version
            events = try value.events.map { event in
                guard let permission = TrustEvent.Permission(rawValue: event.permission) else {
                    throw TrialError.Rejected
                }
                return TrustEvent(
                    version: event.version,
                    permission: permission,
                    packet: event.packet
                )
            }
        }
    }

    extension RustTrialEngine {
        static func trustAction(
            _ action: PortableAction,
            signer: (any TrialManagementSigner)?,
            exchange: TrialExchange
        ) throws
            -> PortableResult
        {
            switch action {
            case .pendingCount:
                let entries = try exchange.history()
                return .pendingCount(entries.count { $0.incoming && $0.status == .reviewing })
            case .changeTrust(let primary, let secondary, let permission):
                guard let signer else { throw TrialError.Unavailable }
                return try .signedTrust(
                    exchange.changeTrust(
                        primaryId: primary,
                        secondaryId: secondary,
                        permission: permission.rawValue,
                        signer: ManagementBridge(signer)
                    )
                )
            case .trustHistory:
                return try .trustHistory(exchange.trustHistory().map(TrustHistory.init))
            case .inspectTrust(let data):
                return try .trustChange(TrustHistory(exchange.inspectTrust(packet: data)))
            case .applyTrust(let data):
                return try .trustChange(TrustHistory(exchange.applyTrust(packet: data)))
            default: throw TrialError.Rejected
            }
        }
    }
#endif
