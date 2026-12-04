// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

// Each `switch` is exhaustive and has no `default` case. A new value in the
// Rust core is then a compile error here, not a wrong label.

extension ProfilePurpose {
    var label: LocalizedStringKey {
        switch self {
        case .signature: "Signatures of signed objects"
        case .capsuleEncryption: "Encryption of capsules"
        case .localStorageEncryption: "Encryption of local storage"
        }
    }
}

extension ProfileStatus {
    var label: LocalizedStringKey {
        switch self {
        case .candidate: "Candidate"
        case .implementedCandidate: "Implemented candidate"
        }
    }

    var explanation: LocalizedStringKey {
        switch self {
        case .candidate:
            """
            The specification describes this profile as a candidate. Its format is not final, \
            and this version of Pact does not implement it.
            """
        case .implementedCandidate:
            "Pact implements this candidate profile. Its format can change."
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
