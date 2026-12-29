// SPDX-License-Identifier: MPL-2.0

import Dispatch
import Foundation
import PactCoreFFI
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

    @Test(arguments: [AccessPolicy.userPresence, .unlockedDevice])
    func theMarkerCannotReplaceTheStoredACL(policy: AccessPolicy) throws {
        let expected = try KeychainSecureStorage.accessControl(for: policy)
        let reference = Data([1])
        let attributes: [CFString: Any] = [
            kSecAttrGeneric: KeychainSecureStorage.marker(of: policy),
            kSecAttrAccessible: kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
            kSecAttrSynchronizable: false,
            kSecAttrAccessControl: try KeychainSecureStorage.accessControl(for: policy),
            kSecValuePersistentRef: reference,
        ]
        func validate(_ candidate: [CFString: Any]) throws -> Data {
            try KeychainSecureStorage.validate(candidate, policy: policy, access: expected)
        }
        #expect(try validate(attributes) == reference)
        for key in attributes.keys {
            var missing = attributes
            missing.removeValue(forKey: key)
            #expect(throws: PactCoreError.storageFailure) { try validate(missing) }
        }
        let other: AccessPolicy = policy == .userPresence ? .unlockedDevice : .userPresence
        let invalid: [CFString: Any] = [
            kSecAttrGeneric: KeychainSecureStorage.marker(of: other),
            kSecAttrAccessible: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
            kSecAttrSynchronizable: true,
            kSecAttrAccessControl: try KeychainSecureStorage.accessControl(for: other),
            kSecValuePersistentRef: Data(),
        ]
        for (key, value) in invalid {
            var modified = attributes
            modified[key] = value
            #expect(throws: PactCoreError.storageFailure) { try validate(modified) }
        }
    }

    @Test func aReplacementOrAnUpdateAfterTheAttributeCheckIsRejected() throws {
        let storage = KeychainSecureStorage(promptReason: "Test")
        let expected = try KeychainSecureStorage.accessControl(for: .userPresence)
        let reference = Data([1])
        let value = Data(repeating: 42, count: try #require(SecretItem.vaultDekA.byteCount))
        var result: [CFString: Any] = [
            kSecAttrService: KeychainSecureStorage.defaultService,
            kSecAttrAccount: KeychainSecureStorage.account(of: .vaultDekA),
            kSecAttrGeneric: KeychainSecureStorage.marker(of: .userPresence),
            kSecAttrAccessible: kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
            kSecAttrSynchronizable: false,
            kSecAttrAccessControl: expected,
            kSecValuePersistentRef: reference,
            kSecValueData: value,
        ]
        func copy(checked reference: Data? = reference) throws -> Data {
            try storage.copyValue(
                result,
                item: .vaultDekA,
                policy: .userPresence,
                access: expected,
                reference: reference
            )
        }
        #expect(try copy() == value)
        #expect(try copy(checked: nil) == value)
        result[kSecAttrAccessGroup] = "group.dev.po4yka.pact"
        #expect(throws: PactCoreError.storageFailure) { try copy(checked: nil) }
        result[kSecAttrAccessGroup] = nil
        result[kSecValuePersistentRef] = Data([2])
        #expect(throws: PactCoreError.storageFailure) { try copy() }
        result[kSecValuePersistentRef] = reference
        result[kSecAttrAccessControl] = try KeychainSecureStorage.accessControl(
            for: .unlockedDevice
        )
        #expect(throws: PactCoreError.storageFailure) { try copy() }
        #expect(throws: PactCoreError.storageFailure) { try copy(checked: nil) }
    }

    @Test func adaptersSerializeAccessToTheSameSlot() {
        let exclusive = NSLock()
        DispatchQueue.concurrentPerform(iterations: 64) { _ in
            let adapter = KeychainSecureStorage(promptReason: "Test")
            do {
                try adapter.withSlot(.recipientSeedA) {
                    guard exclusive.try() else {
                        Issue.record("Two adapters entered the same slot.")
                        return
                    }
                    defer { exclusive.unlock() }
                    adapter.cancelAuthorization()
                }
                #expect(throws: PactCoreError.locked) { try adapter.contains(.recipientSeedA) }
            } catch {
                Issue.record(error)
            }
        }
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
