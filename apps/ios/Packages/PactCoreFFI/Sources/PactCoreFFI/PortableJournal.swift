// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// Device enrollment and recovery operations for an unlocked journal.
    public enum PortableAction: Sendable, CustomStringConvertible, CustomDebugStringConvertible {
        /// Diagnostic text must omit the recovery key and the archive contents.
        public var description: String { "PortableAction" }
        /// Debug output has the same restriction.
        public var debugDescription: String { description }

        case notificationInvitation(Data), notificationTag(Data, String, Data?)
        case links, proof(Data), admit(Data, Data), accept(Data)
        case export(haptics: Bool), restore(file: Data, key: String), recovered, clear

        /// Only a proof or admission can request a device signature.
        public var signs: Bool {
            switch self {
            case .proof, .admit: true
            default: false
            }
        }
    }

    /// A signed link does not add a contact or authorize a new route.
    public struct DeviceLink: Sendable {
        /// The primary device's verified name and fingerprint.
        public let primary: String
        /// The admitted device's verified name and fingerprint.
        public let secondary: String
        /// The signed admission for delivery to another paired device.
        public let event: Data
    }

    /// A historical contact. It has no local relationship identifier.
    public struct ArchivedContact: Sendable {
        /// The archived device name.
        public let name: String
        /// The archived fingerprint.
        public let fingerprint: String
        /// Revocation as recorded on the exporting device.
        public let revoked: Bool
    }

    /// Archive rows for display only.
    public struct ArchivedData: Sendable {
        /// The user can choose to apply this preference in Vault.
        public enum Haptics: Sendable { case enabled, disabled }
        /// Device descriptions without permissions.
        public let contacts: [ArchivedContact]
        /// Completed history without live operations.
        public let history: [JournalRecord]
        /// The old haptics preference, if present.
        public let haptics: Haptics?
    }

    /// A file, a read-only view, or the current enrollment list.
    public enum PortableResult: Sendable, CustomStringConvertible, CustomDebugStringConvertible {
        /// Diagnostic text must omit the recovery key and the archive contents.
        public var description: String { "PortableResult" }
        /// Debug output has the same restriction.
        public var debugDescription: String { description }

        case invitation(code: String, tag: String), notificationTag(String?)
        case links([DeviceLink]), proof(Data), admission(Data)
        case archive(file: Data, key: String), recovered(ArchivedData)
    }
#endif
