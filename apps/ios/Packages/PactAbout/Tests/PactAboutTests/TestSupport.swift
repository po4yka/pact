// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI

/// The first call can fail before the core returns its fixed result.
actor FakePactCore: PactCore {
    nonisolated func cancelStorageProbes() {}

    private let result: Result<CoreInfo, PactCoreError>
    private var firstFailure: PactCoreError?

    init(result: Result<CoreInfo, PactCoreError>, firstFailure: PactCoreError? = nil) {
        self.result = result
        self.firstFailure = firstFailure
    }

    func probeSecureStorage(
        _ storage: any SecureStorage,
        policy: AccessPolicy
    ) async throws(PactCoreError) -> ProtectionLevel {
        throw .unsupportedCapability
    }

    func coreInfo() async throws(PactCoreError) -> CoreInfo {
        if let firstFailure {
            self.firstFailure = nil
            throw firstFailure
        }
        return try result.get()
    }
}

/// The description of a core with the three profiles.
let sampleCoreInfo = CoreInfo(
    coreVersion: "0.1.0",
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
