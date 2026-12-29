// SPDX-License-Identifier: MPL-2.0

import Foundation
import LocalAuthentication
import PactCoreFFI
import Security
import Testing

@testable import PactPlatform

/// Returns `true` if the device can evaluate `.deviceOwnerAuthentication`:
/// a passcode is set, or a simulator has enrolled biometrics.
nonisolated private func deviceOwnerAuthenticationIsAvailable() -> Bool {
    unsafe LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
}

/// The prompt tests need a person or a script that answers the system
/// prompt, for example the Face ID match of the simulator. They run only when
/// the environment variable is `1`.
nonisolated private let promptTestsAreEnabled =
    ProcessInfo.processInfo.environment["PACT_KEYCHAIN_PROMPT_TESTS"] == "1"

/// A storage with its own Keychain service. `deinit` cannot throw, so each test
/// deletes its items at the end.
nonisolated private struct TestStorage {
    let service = "dev.po4yka.pact.tests.\(UUID().uuidString)"
    var storage: KeychainSecureStorage {
        KeychainSecureStorage(service: service, promptReason: "Pact test")
    }

    func removeAll() {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecUseDataProtectionKeychain: true,
        ]
        SecItemDelete(query as CFDictionary)
    }
}

/// These tests run inside the application, because the Keychain needs the
/// entitlements of an application: a test bundle without a host application
/// gets `errSecMissingEntitlement`.
@Suite("Keychain secure storage")
nonisolated struct KeychainSecureStorageTests {
    let secret = Data(repeating: 0x5A, count: 32)

    @Test func aMissingItemOpensAsNil() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        #expect(try test.storage.open(.vaultDekA, policy: .userPresence) == nil)
    }

    @Test func theDeleteOfAMissingItemSucceeds() throws {
        let test = TestStorage()
        try test.storage.delete(.vaultDekA)
    }

    @Test func retirementInvalidatesTheRegisteredContext() throws {
        let prompts = KeychainPrompts()
        let context = LAContext()
        let pending = KeychainPrompt(context: context)
        try prompts.register(pending)
        defer { prompts.remove(pending) }
        prompts.cancel()
        var error: NSError?
        let usable = unsafe context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error)
        #expect(!usable)
        #expect(error?.code == LAError.invalidContext.rawValue)
        #expect(throws: PactCoreError.locked) {
            try prompts.register(KeychainPrompt(context: LAContext()))
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func aRetiredAdapterCanOnlyRemoveThePublicProbe() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        let storage = test.storage
        _ = try storage.protect(.storageProbe, policy: .userPresence, secret: secret)
        storage.cancelAuthorization()
        #expect(throws: PactCoreError.locked) {
            try storage.open(.storageProbe, policy: .userPresence)
        }
        #expect(throws: PactCoreError.locked) { try storage.delete(.vaultDekA) }
        try storage.delete(.storageProbe)
        #expect(try !test.storage.contains(.storageProbe))
    }

    @Test func protectNeedsDeviceOwnerAuthentication() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        if deviceOwnerAuthenticationIsAvailable() {
            #expect(
                try test.storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
                    == .keychain
            )
        } else {
            #expect(throws: PactCoreError.unsupportedCapability) {
                try test.storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
            }
            #expect(try test.storage.open(.vaultDekA, policy: .userPresence) == nil)
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func protectDoesNotReplaceAnItem() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        _ = try test.storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
        #expect(try test.storage.contains(.vaultDekA))
        #expect(try !test.storage.contains(.recipientSeedB))
        #expect(throws: PactCoreError.storageFailure) {
            try test.storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func anUnlockedDeviceItemOpensWithoutAPrompt() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        let anchor = Data(repeating: 0x3C, count: 72)
        let storage = test.storage
        _ = try storage.protect(.vaultAnchorA, policy: .unlockedDevice, secret: anchor)
        #expect(try storage.open(.vaultAnchorA, policy: .unlockedDevice) == anchor)
        #expect(throws: PactCoreError.storageFailure) {
            try storage.open(.vaultAnchorA, policy: .userPresence)
        }
        #expect(throws: PactCoreError.malformedInput) {
            try storage.protect(.vaultAnchorB, policy: .unlockedDevice, secret: Data(count: 32))
        }
        #expect(throws: PactCoreError.malformedInput) {
            try storage.protect(.vaultDekB, policy: .userPresence, secret: Data(count: 72))
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func theDeleteRemovesTheItemWithoutAPrompt() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        _ = try test.storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
        try test.storage.delete(.vaultDekA)
        #expect(try test.storage.open(.vaultDekA, policy: .userPresence) == nil)
    }

    @Test(arguments: ["other-policy", "user-presence"])
    func anItemWithWeakerAccessibilityIsRejected(marker: String) throws {
        let test = TestStorage()
        defer { test.removeAll() }
        let attributes: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: test.service,
            kSecAttrAccount: "vault-dek",
            kSecAttrAccessible: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
            kSecAttrGeneric: Data(marker.utf8),
            kSecUseDataProtectionKeychain: true,
            kSecValueData: secret,
        ]
        try #require(SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess)
        #expect(throws: PactCoreError.storageFailure) {
            try test.storage.open(.vaultDekA, policy: .userPresence)
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func aPresenceMarkerWithAnEmptyACLIsRejected() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        let attributes: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: test.service,
            kSecAttrAccount: "vault-dek",
            kSecAttrSynchronizable: false,
            kSecUseDataProtectionKeychain: true,
            kSecAttrAccessControl: try KeychainSecureStorage.accessControl(for: .unlockedDevice),
            kSecAttrGeneric: KeychainSecureStorage.marker(of: .userPresence),
            kSecValueData: secret,
        ]
        try #require(SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess)
        #expect(throws: PactCoreError.storageFailure) {
            try test.storage.open(.vaultDekA, policy: .userPresence)
        }
    }

    /// The share extension can write to the Keychain through the App Group (ADR-056). The two
    /// items differ only in the access group.
    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func anItemOfTheAppGroupIsRejected() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        var attributes: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: test.service,
            kSecAttrAccount: "vault-dek",
            kSecAttrSynchronizable: false,
            kSecUseDataProtectionKeychain: true,
            kSecAttrAccessControl: try KeychainSecureStorage.accessControl(for: .unlockedDevice),
            kSecAttrGeneric: KeychainSecureStorage.marker(of: .unlockedDevice),
            kSecValueData: secret,
        ]
        try #require(SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess)
        #expect(try test.storage.open(.vaultDekA, policy: .unlockedDevice) == secret)
        test.removeAll()
        attributes[kSecAttrAccessGroup] = "group.dev.po4yka.pact"
        try #require(SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess)
        #expect(throws: PactCoreError.storageFailure) {
            try test.storage.open(.vaultDekA, policy: .unlockedDevice)
        }
    }

    @Test(.enabled(if: promptTestsAreEnabled && deviceOwnerAuthenticationIsAvailable()))
    func openReturnsTheSecretAfterThePrompt() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        _ = try test.storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
        #expect(try test.storage.open(.vaultDekA, policy: .userPresence) == secret)
    }

    @Test(.enabled(if: promptTestsAreEnabled && deviceOwnerAuthenticationIsAvailable()))
    func theRustProbeAcceptsTheKeychain() async throws {
        let test = TestStorage()
        defer { test.removeAll() }
        let level = try await RustPactCore().probeSecureStorage(test.storage, policy: .userPresence)
        #expect(level == .keychain)
    }

    @Test(.enabled(if: promptTestsAreEnabled && deviceOwnerAuthenticationIsAvailable()))
    func theRealKeychainReopensTheRotatedVaultAndRecipientSeed() async throws {
        let test = TestStorage()
        let manager = FileManager.default
        let location = manager.temporaryDirectory.appending(path: UUID().uuidString)
        defer {
            test.removeAll()
            try? manager.removeItem(at: location)
        }
        let files = try VaultDirectory.prepare(in: location)
        func controller() throws -> RustPactVault {
            let storage = test.storage
            return try RustPactVault(
                directory: location.path,
                storage: storage,
                readBootTime: DeviceBootClock.read,
                protectFiles: files.protectFiles
            )
        }
        let initial = try controller()
        #expect(try await initial.perform(.create).keyGeneration == 1)
        _ = try await initial.perform(.setLabel("Example vault"))
        #expect(try await initial.perform(.rotateDataKey).keyGeneration == 2)
        let rotated = try await initial.perform(.rotateRecipientSeed)
        #expect(rotated.recipientGeneration == 2)
        #expect(rotated.keyGeneration == 2)
        #expect(rotated.label == "Example vault")
        #expect(try test.storage.contains(.recipientSeedB))
        try initial.lock()

        let reopened = try controller()
        let status = try await reopened.perform(.unlock)
        #expect(status == rotated)
        #expect(try await reopened.perform(.verifyRecipientSeed) == status)
        try reopened.lock()
    }

}
