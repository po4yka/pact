// SPDX-License-Identifier: MPL-2.0

// The fake core exists only in a debug build. A release build has no code of
// this file and no way to select it (AGENTS.md, invariant 10).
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
                        status: .candidate
                    ),
                ]
            )
        }
    }
#endif
