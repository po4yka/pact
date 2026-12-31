// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactPlatform
    import PactRequests

    nonisolated extension TrialRequestSession {
        /// A biometric key that ended stops the pairing with a reason, so that the user decides
        /// between a new key and no key. A pairing without a word would remove the key that the
        /// contact stored.
        func confirmBiometricKey() async throws(PairingFailure) {
            switch await checkBiometricKey() {
            case nil: return
            case .ended: throw .biometricKeyEnded
            case .cancelled: throw .cancelled
            case .lockedOut: throw .biometricKeyLocked
            case .notRecognized: throw .biometricCheckFailed
            case .unavailable:
                throw signer.biometricKeyProblem() == .blocked
                    ? .biometricKeyBlocked : .biometricKeyUnreadable
            }
        }

        /// Settles an unconfirmed biometric key before a pairing offers it. A prompt blocks its
        /// thread, so it runs on a queue of its own. The result says why no pairing must start.
        func checkBiometricKey() async -> BiometricKeyError? {
            let signer = signer
            let reason = ApprovalPromptReason.biometricKeyCheck
            return await withCheckedContinuation { done in
                DispatchQueue.global(qos: .userInitiated).async {
                    do throws(BiometricKeyError) {
                        try signer.confirmBiometricKey(reason: reason)
                        done.resume(returning: nil)
                    } catch {
                        done.resume(returning: error)
                    }
                }
            }
        }
    }
#endif
