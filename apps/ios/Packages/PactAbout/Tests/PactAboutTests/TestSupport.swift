// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI

/// A ``PactCore`` for tests. It returns one fixed result.
struct FakePactCore: PactCore {
    func cancelStorageProbes() {}

    let result: Result<CoreInfo, PactCoreError>

    func probeSecureStorage(
        _ storage: any SecureStorage,
        policy: AccessPolicy
    ) async throws(PactCoreError) -> ProtectionLevel {
        throw .unsupportedCapability
    }

    func coreInfo() async throws(PactCoreError) -> CoreInfo {
        try result.get()
    }
}

/// The description of a core with the three candidate profiles.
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
            status: .candidate
        ),
    ]
)
