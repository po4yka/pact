// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Testing

private struct InvalidSlot: SecureStorage {
    func cancelAuthorization() {}

    let count: Int

    func contains(_ item: SecretItem) -> Bool { false }
    func delete(_ item: SecretItem) {}

    func protect(
        _ item: SecretItem,
        policy: AccessPolicy,
        secret: Data
    ) throws(PactCoreError) -> ProtectionLevel {
        guard item == .storageProbe, secret.count == item.byteCount else {
            throw .internalFailure
        }
        return .keychain
    }

    func open(_ item: SecretItem, policy: AccessPolicy) -> Data? {
        Data(repeating: 1, count: count)
    }
}

@Test(arguments: [0, 31, 33, 1025])
func rejectsAnInvalidNativeSlotSize(_ count: Int) async {
    await #expect(throws: PactCoreError.storageFailure) {
        try await RustPactCore().probeSecureStorage(
            InvalidSlot(count: count),
            policy: .userPresence
        )
    }
}

@Test func eachItemHasTheLengthThatTheRustCoreGives() {
    for item in SecretItem.allCases {
        let anchor = item == .vaultAnchorA || item == .vaultAnchorB
        #expect(item.byteCount == (anchor ? 72 : 32), "\(item)")
    }
}
