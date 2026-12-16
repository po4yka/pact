// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

extension ProfilePurpose {
    var label: LocalizedStringKey {
        switch self {
        case .signature: "Digital signatures"
        case .capsuleEncryption: "Encryption of capsules"
        case .localStorageEncryption: "Vault encryption"
        }
    }
}

extension ProfileStatus {
    var usage: LocalizedStringKey {
        switch self {
        case .candidate: "Not used in this version"
        case .implementedCandidate: "Used in this version"
        }
    }

    var label: LocalizedStringKey {
        switch self {
        case .candidate: "Candidate"
        case .implementedCandidate: "Implemented candidate"
        }
    }

    var explanation: LocalizedStringKey {
        switch self {
        case .candidate:
            "This profile is under review. This version of Pact does not use it."
        case .implementedCandidate:
            "Pact uses this candidate to encrypt local vault data. Its format is under review."
        }
    }
}

extension PactCoreError {
    var message: LocalizedStringKey {
        switch self {
        case .unsupportedCapability:
            "This device or this version of Pact does not have the necessary capability."
        case .locked: "Pact is locked."
        case .cancelled: "The operation was cancelled."
        case .invalidEvidence: "A proof is not valid. Pact rejected the operation."
        case .staleState: "The data is not current. Pact rejected the operation."
        case .storageFailure: "Pact could not read or write its data."
        case .malformedInput: "The data has an incorrect format. Pact rejected it."
        case .internalFailure: "Pact had an internal error. The operation has no result."
        case .outcomeUnknown:
            "Pact could not confirm the result. Open the data again to see the current state."
        }
    }
}
