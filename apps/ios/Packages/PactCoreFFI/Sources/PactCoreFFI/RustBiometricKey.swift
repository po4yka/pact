// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    import Foundation
    internal import PactTrialBindings

    extension RustTrialEngine {
        func approveWithoutBiometricKey(_ operation: OperationID)
            async throws(TrialFailure) -> Data
        {
            try await run { try $0.approveWithoutBiometricKey(operationId: operation.bytes) }
        }
    }

    extension ApprovalBiometricKey {
        /// The core knows that the device has no key that can sign, another key, or a key that it
        /// cannot read. Only the signer knows why there is no key.
        init(_ key: TrialBiometricKey, signer: any TrialSigner) {
            switch key {
            case .notUsed: self = .notUsed
            case .ready: self = .ready
            case .missing: self = .unusable(signer.biometricKeyProblem())
            case .replaced: self = .unusable(.replaced)
            case .unreadable:
                self = .unusable(signer.biometricKeyProblem() == .blocked ? .blocked : .unknown)
            }
        }
    }

    extension ContactBiometricKey {
        init(_ key: TrialPeerKey) {
            switch key {
            case .none: self = .none
            case .reported: self = .reported
            case .notExpected: self = .notExpected
            }
        }
    }
#endif
