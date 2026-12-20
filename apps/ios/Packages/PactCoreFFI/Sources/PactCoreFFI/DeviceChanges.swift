// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// Device-wide receive key information. Each relationship still needs direct confirmation.
    public struct ReceiveGeneration: Sendable {
        /// Generation one is the original pairing.
        public let generation: UInt64
        /// Relationships that need the current key.
        public let pending: [Data]
        /// Whether a transition period remains for a previous generation.
        public let overlap: Bool
    }

    /// A saved step of a recipient key change for one relationship.
    public struct DeviceRotation: Sendable {
        /// The local state, independent of whether the carrier delivered a file.
        public enum Phase: Sendable { case idle, offer, challenge, proof, complete }
        /// Which step to display.
        public let phase: Phase
        /// Exact encrypted bytes for delivery, if available.
        public let packet: Data

        /// A suspended challenge has the same phase as a signed challenge.
        public var requestsPaused: Bool {
            switch phase {
            case .offer, .challenge: true
            case .idle, .proof, .complete: false
            }
        }
    }

    /// A private introduction mediated by a linked device.
    public struct ContactIntroduction: Sendable {
        /// Name from the verified card.
        public let peerName: String
        /// Full device fingerprint.
        public let peerID: String
        /// Current message number.
        public let step: Int
        /// Only nonempty outbound packets can be sent.
        public let packet: Data
    }

    /// Local permission to exchange revocation updates.
    public struct CircleMember: Sendable, Identifiable {
        /// A local relationship identifier.
        public let id: Data
        /// The name on the saved card.
        public let name: String
        /// Full identifier of the paired device.
        public let fingerprint: String
        /// The user included this pin in the circle.
        public let member: Bool
        /// Local distrust always takes precedence.
        public let blocked: Bool
        /// Rust has the original signed self-revocation.
        public let hasEvent: Bool
        /// Whether a primary device introduced the peer.
        public let introduced: Bool
    }

    /// A verified observation. It cannot establish that a device is current.
    public struct CircleReport: Sendable {
        /// The local device record that matches the event.
        public let subject: CircleMember
        /// Time according to the sender.
        public let issued: Date
        /// The original device signed its revocation.
        public let revocation: Bool
    }
#endif

#if DEBUG && canImport(PactTrialRustFFI)
    import PactTrialBindings

    extension ReceiveGeneration {
        init(_ raw: TrialDeviceRotation) {
            self.init(generation: raw.generation, pending: raw.pending, overlap: raw.overlap)
        }
    }

    extension DeviceRotation {
        init(_ raw: TrialRotation) {
            phase =
                switch raw.phase {
                case .idle: .idle
                case .offer: .offer
                case .challenge: .challenge
                case .proof: .proof
                case .complete: .complete
                }
            packet = raw.packet
        }
    }

    extension ContactIntroduction {
        init(_ raw: TrialIntroduction) {
            peerName = raw.peerName
            peerID = raw.peerId
            step = Int(raw.step)
            packet = raw.packet
        }
    }

    extension CircleMember {
        init(_ raw: TrialCircleMember) {
            id = raw.id
            name = raw.name
            fingerprint = raw.fingerprint
            member = raw.member
            blocked = raw.status != .paired
            hasEvent = raw.status == .revoked
            introduced = raw.introduced
        }
    }
#endif
