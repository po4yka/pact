// SPDX-License-Identifier: MPL-2.0

import Foundation
import LocalAuthentication
import PactCoreFFI
import Security
import Testing

import PactPlatform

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
        #expect(try test.storage.open(.vaultDek, policy: .userPresence) == nil)
    }

    @Test func theDeleteOfAMissingItemSucceeds() throws {
        let test = TestStorage()
        try test.storage.delete(.vaultDek)
    }

    @Test func protectNeedsDeviceOwnerAuthentication() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        if deviceOwnerAuthenticationIsAvailable() {
            #expect(
                try test.storage.protect(.vaultDek, policy: .userPresence, secret: secret)
                    == .keychain
            )
        } else {
            #expect(throws: PactCoreError.unsupportedCapability) {
                try test.storage.protect(.vaultDek, policy: .userPresence, secret: secret)
            }
            #expect(try test.storage.open(.vaultDek, policy: .userPresence) == nil)
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func protectDoesNotReplaceAnItem() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        _ = try test.storage.protect(.vaultDek, policy: .userPresence, secret: secret)
        #expect(throws: PactCoreError.storageFailure) {
            try test.storage.protect(.vaultDek, policy: .userPresence, secret: secret)
        }
    }

    @Test(.enabled(if: deviceOwnerAuthenticationIsAvailable()))
    func theDeleteRemovesTheItemWithoutAPrompt() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        _ = try test.storage.protect(.vaultDek, policy: .userPresence, secret: secret)
        try test.storage.delete(.vaultDek)
        #expect(try test.storage.open(.vaultDek, policy: .userPresence) == nil)
    }

    @Test func anItemWithADifferentPolicyIsRejected() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        // An item that a different policy wrote. It has no access control, so
        // the test needs no passcode.
        let attributes: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: test.service,
            kSecAttrAccount: "vault-dek",
            kSecAttrAccessible: kSecAttrAccessibleWhenUnlockedThisDeviceOnly,
            kSecAttrGeneric: Data("other-policy".utf8),
            kSecUseDataProtectionKeychain: true,
            kSecValueData: secret,
        ]
        try #require(SecItemAdd(attributes as CFDictionary, nil) == errSecSuccess)
        #expect(throws: PactCoreError.storageFailure) {
            try test.storage.open(.vaultDek, policy: .userPresence)
        }
    }

    @Test(.enabled(if: promptTestsAreEnabled && deviceOwnerAuthenticationIsAvailable()))
    func openReturnsTheSecretAfterThePrompt() throws {
        let test = TestStorage()
        defer { test.removeAll() }
        _ = try test.storage.protect(.vaultDek, policy: .userPresence, secret: secret)
        #expect(try test.storage.open(.vaultDek, policy: .userPresence) == secret)
    }

    @Test(.enabled(if: promptTestsAreEnabled && deviceOwnerAuthenticationIsAvailable()))
    func theRustProbeAcceptsTheKeychain() async throws {
        let test = TestStorage()
        defer { test.removeAll() }
        let level = try await RustPactCore().probeSecureStorage(test.storage, policy: .userPresence)
        #expect(level == .keychain)
    }
}
