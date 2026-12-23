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
        /// Finds the contact whose route a received capsule names. The result proves nothing.
        case sender(Data)
        case rotation(Data), startRotation(Data), advanceRotation(Data, Data)
        case introduceContact(Data, Data), previewIntroduction(Data, Data), advanceIntroduction(
            Data,
            Data
        )
        case currentIntroduction, cancelIntroduction
        case circle, membership(Data, Bool), report(Data, Data)
        case inspectReport(Data, Data), applyReport(Data, Data, Data)
        case remote(RemoteCommand, Data, String, Data)
        case links, proof(Data), admit(Data, Data), accept(Data)
        case pendingCount
        case inspectDevice(Data), changeTrust(String, String, TrustEvent.Permission)
        case trustHistory, inspectTrust(Data), applyTrust(Data)
        case deviceKeys, rotateDevice(emergency: Bool)
        case emergencyCopy(Data)
        case checkLostDevice(Data)
        case export(haptics: Bool), restore(file: Data, key: String), recovered, clear

        /// The app sets an authorization reason before any signing operation.
        public var signs: Bool {
            switch self {
            case .changeTrust, .proof, .admit, .startRotation, .advanceRotation, .introduceContact,
                .advanceIntroduction, .report, .remote(.sign, _, _, _), .remote(.endorse, _, _, _):
                true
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
        /// The signed admission. Empty when this phone cannot export the link.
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

    /// A new device can show the old public card but cannot inherit its authority.
    public struct ReplacementPlan: Sendable {
        /// Name of the phone that exported the archive.
        public let sourceName: String
        /// Old fingerprint for comparison.
        public let sourceID: String
        /// New fingerprint for the next pairing.
        public let replacementID: String
        /// Unblocked contacts without a local pairing or block.
        public let remainingIDs: [String]
    }

    /// Archive rows for display only.
    public struct ArchivedData: Sendable {
        /// The user can choose to apply this preference in Vault.
        public enum Haptics: Sendable { case enabled, disabled }
        /// Absent when an older archive has no exporting card.
        public let replacement: ReplacementPlan?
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
        case sender(Data?)
        case rotation(DeviceRotation), introduction(ContactIntroduction?)
        case circle([CircleMember]), report(Data), inspected(CircleReport)
        case remote(RemoteProgress)
        case pendingCount(Int)
        case linkPreview(DeviceLink), signedTrust(Data)
        case links([DeviceLink]), proof(Data), admission(Data)
        case archive(file: Data, key: String), recovered(ArchivedData)
        case trustHistory([TrustHistory]), trustChange(TrustHistory)
        case deviceKeys(ReceiveGeneration)
        case emergency(Data)
        case checkedLostDevice(Bool)
    }
#endif
