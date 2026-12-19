// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// The person who asks will collect the child or give the keys to the named person.
    public struct FamilyAction: Sendable, Equatable, CustomStringConvertible {
        /// The two actions with predefined meanings.
        public enum Kind: Sendable, Hashable { case collectChild, handOverKeys }
        /// The selected action.
        public var kind: Kind = .collectChild
        /// The child or the recipient of the keys.
        public var subject = ""
        /// Where the action will take place.
        public var place = ""
        /// Exact time in UTC, with minute precision.
        public var atUTC = ""
        /// An empty draft.
        public init() {}
        /// The draft must not appear in diagnostics.
        public var description: String { "FamilyAction" }
    }

    /// A request for a decision, separate from a change in trust.
    public enum DeviceChange: Sendable, Hashable { case admission, revocation }

    /// The exact device and keys of a proposed change.
    public struct DeviceTarget: Sendable, Equatable, CustomStringConvertible {
        /// The fingerprint of the paired device.
        public let deviceID: String
        /// The full hash of its key bundle.
        public let bundleHash: String
        /// Diagnostic text omits both fingerprints.
        public var description: String { "DeviceTarget" }
    }

    /// The relationship identifier in a draft selects a local card.
    public enum ActionDraft: Sendable, Equatable {
        case family(FamilyAction)
        case device(DeviceChange, relationshipID: Data)
    }
#endif

#if DEBUG && canImport(PactTrialRustFFI)
    import PactTrialBindings

    extension FamilyAction {
        init(_ action: TrialAction) {
            switch action.kind {
            case .collectChild: kind = .collectChild
            case .handOverKeys: kind = .handOverKeys
            }
            subject = action.subject
            place = action.place
            atUTC = action.atUtc
        }

        var binding: TrialAction {
            TrialAction(
                kind: kind == .collectChild ? .collectChild : .handOverKeys,
                subject: subject,
                place: place,
                atUtc: atUTC
            )
        }
    }

    extension DeviceTarget {
        init(_ target: TrialDeviceTarget) {
            self.init(deviceID: target.deviceId, bundleHash: target.bundleHash)
        }

        var binding: TrialDeviceTarget {
            TrialDeviceTarget(deviceId: deviceID, bundleHash: bundleHash)
        }
    }

    extension RustTrialEngine {
        func previewAction(_ draft: ActionDraft) async throws(TrialFailure) -> ApprovalTerms {
            try await run { exchange in
                switch draft {
                case .family(let action):
                    return .family(FamilyAction(try trialActionPreview(action: action.binding)))
                case .device(let change, let id):
                    let target = try exchange.deviceTarget(relationshipId: id)
                    return .device(change, DeviceTarget(target))
                }
            }
        }

        func requestAction(_ terms: ApprovalTerms) async throws(TrialFailure) -> Data {
            try await run { exchange in
                let value: TrialReviewTerms
                switch terms {
                case .family(let action): value = .actionApproval(action: action.binding)
                case .device(.admission, let target):
                    value = .deviceAdmission(device: target.binding)
                case .device(.revocation, let target):
                    value = .deviceRevocation(device: target.binding)
                case .contactCheck, .claimConfirmation: throw TrialError.Rejected
                }
                return try exchange.requestAction(terms: value)
            }
        }
    }
#endif
