// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import Foundation
import Security
import Testing

@testable import PactPlatform

/// The mappings of the Keychain adapter. The tests that use the Keychain are
/// in `PactTests`, because the Keychain needs a host application.
@Suite("Keychain mappings")
struct KeychainSecureStorageMappingTests {
    @Test func eachItemHasItsOwnAccount() {
        let accounts = SecretItem.allCases.map(KeychainSecureStorage.account(of:))
        #expect(Set(accounts).count == SecretItem.allCases.count)
        #expect(KeychainSecureStorage.account(of: .vaultDekA) == "vault-dek")
    }

    @Test func eachPolicyHasItsOwnMarker() {
        let markers = AccessPolicy.allCases.map(KeychainSecureStorage.marker(of:))
        #expect(Set(markers).count == AccessPolicy.allCases.count)
    }

    @Test func userPresenceUsesTheUserPresenceFlag() throws {
        #expect(try KeychainSecureStorage.accessFlags(for: .userPresence) == .userPresence)
    }

    @Test func unlockedDeviceUsesNoFlag() throws {
        #expect(try KeychainSecureStorage.accessFlags(for: .unlockedDevice).isEmpty)
    }

    @Test func currentBiometryFailsClosed() {
        #expect(throws: PactCoreError.unsupportedCapability) {
            try KeychainSecureStorage.accessFlags(for: .currentBiometry)
        }
        let storage = KeychainSecureStorage(
            service: "dev.po4yka.pact.tests.mapping",
            promptReason: "Test"
        )
        #expect(throws: PactCoreError.unsupportedCapability) {
            try storage.protect(.vaultDekA, policy: .currentBiometry, secret: Data([1]))
        }
        #expect(throws: PactCoreError.unsupportedCapability) {
            try storage.open(.vaultDekA, policy: .currentBiometry)
        }
    }

    @Test(arguments: [
        (errSecUserCanceled, PactCoreError.cancelled),
        (errSecAuthFailed, PactCoreError.cancelled),
        (errSecInteractionNotAllowed, PactCoreError.locked),
        (errSecMissingEntitlement, PactCoreError.storageFailure),
        (errSecDuplicateItem, PactCoreError.storageFailure),
        (errSecParam, PactCoreError.storageFailure),
    ])
    func eachStatusMapsToATypedError(status: OSStatus, expected: PactCoreError) {
        #expect(KeychainSecureStorage.error(of: status) == expected)
    }
}
