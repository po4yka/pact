// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI

    /// A fake ``PactCore`` for the UI tests in `PactUITests`. It returns one
    /// fixed description, so a UI test does not depend on the version of the
    /// Rust core.
    struct UITestFakeCore: PactCore {
        func cancelStorageProbes() {}

        /// The process argument that selects this core. `PactUITests` uses the
        /// same text.
        static let launchArgument = "-PactUITestFakeCore"

        /// The version that the fake core reports. A UI test finds it on the
        /// About screen to prove that the application uses the fake core.
        static let version = "0.0.0-ui-test"

        /// Throws ``PactCoreError/unsupportedCapability``: the UI tests do not
        /// use secure storage.
        func probeSecureStorage(
            _ storage: any SecureStorage,
            policy: AccessPolicy
        ) async throws(PactCoreError) -> ProtectionLevel {
            throw .unsupportedCapability
        }

        func coreInfo() async throws(PactCoreError) -> CoreInfo {
            CoreInfo(
                coreVersion: Self.version,
                profiles: [
                    CryptoProfile(
                        id: ProfileID(rawValue: "Pact-Sign-1"),
                        purpose: .signature,
                        status: .candidate
                    ),
                    CryptoProfile(
                        id: ProfileID(rawValue: "Pact-Seal-2"),
                        purpose: .capsuleEncryption,
                        status: .candidate
                    ),
                    CryptoProfile(
                        id: ProfileID(rawValue: "Pact-Vault-1"),
                        purpose: .localStorageEncryption,
                        status: .implementedCandidate
                    ),
                ]
            )
        }
    }

    /// The guide tests use only the entry check. They cannot open or write a vault.
    nonisolated final class UITestVault: PactVault {
        enum State: String {
            case create, resume, unlock, orphaned, failure
        }

        private let state: State
        init(_ state: State) { self.state = state }

        func entry() async throws(PactCoreError) -> VaultEntry {
            switch state {
            case .create: return .create
            case .resume: return .resume
            case .unlock: return .unlock
            case .orphaned: return .orphaned
            case .failure: throw .locked
            }
        }

        func reset() async throws(PactCoreError) { throw .unsupportedCapability }

        func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus {
            throw .unsupportedCapability
        }

        func prepareJournal() async throws(PactCoreError) -> VaultStatus {
            throw .unsupportedCapability
        }

        func lock() {}
    }

    extension UITestFakeCore: ApprovalService {
        /// The time that the fake waits at each system prompt, so that a UI
        /// test can see the step.
        nonisolated static let stepDuration: Duration = .milliseconds(300)

        /// The time that the fake holds the last of two prompts. A UI test
        /// needs it to see "Step 2 of 2" before the next screen replaces it.
        nonisolated static let lastStepDuration: Duration = .seconds(2)

        /// Shows each step of the fixture of `review`, waits at it, and throws
        /// the error of the fixture at its step. Another review commits.
        nonisolated func decide(
            _ review: ApprovalReview,
            decision: ApprovalDecision,
            reason: @Sendable (AuthorizationStep) -> String,
            progress: @Sendable (AuthorizationStep) async -> Void
        ) async throws(ApprovalError) {
            let fixture = UITestReviewFixture(operationID: review.operationID)
            for position in 1...max(1, review.authorizationPrompts) {
                let step = AuthorizationStep(position: position, total: review.authorizationPrompts)
                _ = reason(step)
                await progress(step)
                let isHeld = step.total == 2 && position == 2
                try? await Task.sleep(for: isHeld ? Self.lastStepDuration : Self.stepDuration)
                if let failure = fixture?.failure, failure.step == position {
                    throw failure.error
                }
            }
        }
    }
#endif
