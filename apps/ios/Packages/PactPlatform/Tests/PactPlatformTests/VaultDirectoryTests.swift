// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Synchronization
import Testing

@testable import PactPlatform

/// A memory-only platform key provider for the database integration test.
private final class TestSlots: SecureStorage {
    private let items = Mutex<[SecretItem: Data]>([:])

    func contains(_ item: SecretItem) -> Bool {
        items.withLock { $0[item] != nil }
    }

    func protect(
        _ item: SecretItem,
        policy: AccessPolicy,
        secret: Data
    ) throws(PactCoreError) -> ProtectionLevel {
        guard policy == .userPresence else { throw .unsupportedCapability }
        let inserted = items.withLock {
            if $0[item] != nil { return false }
            $0[item] = secret
            return true
        }
        guard inserted else { throw .storageFailure }
        return .keychain
    }

    func open(_ item: SecretItem, policy: AccessPolicy) throws(PactCoreError) -> Data? {
        guard policy == .userPresence else { throw .unsupportedCapability }
        return items.withLock { $0[item] }
    }

    func delete(_ item: SecretItem) throws(PactCoreError) {
        items.withLock { $0[item] = nil }
    }
}

@Suite struct VaultDirectoryTests {
    @Test func theDatabaseAndOpenSidecarsHaveTheRequiredAttributes() async throws {
        let manager = FileManager.default
        let directory = manager.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? manager.removeItem(at: directory) }
        #if targetEnvironment(simulator)
            // Some runtimes accept the attribute write but cannot report Complete protection.
            // The production adapter must reject that runtime before SQLite creates any files.
            let probe = manager.temporaryDirectory.appending(path: UUID().uuidString)
            try manager.createDirectory(
                at: probe,
                withIntermediateDirectories: true,
                attributes: [.protectionKey: FileProtectionType.complete]
            )
            defer { try? manager.removeItem(at: probe) }
            try manager.setAttributes(
                [.protectionKey: FileProtectionType.complete],
                ofItemAtPath: probe.path
            )
            if try probe.resourceValues(forKeys: [.fileProtectionKey]).fileProtection != .complete {
                #expect(throws: PactCoreError.storageFailure) {
                    try VaultDirectory.prepare(in: directory)
                }
                #expect(try manager.contentsOfDirectory(atPath: directory.path).isEmpty)
                return
            }
        #endif
        let files = try VaultDirectory.prepare(in: directory)
        let slots = TestSlots()
        let seen = Mutex<Set<String>>([])
        let check = { @Sendable () throws(PactCoreError) -> Void in
            try files.protectFiles()
            do {
                let children = try FileManager.default.contentsOfDirectory(
                    at: directory,
                    includingPropertiesForKeys: nil
                )
                for child in children {
                    let actual = try child.resourceValues(forKeys: [
                        .fileProtectionKey, .isExcludedFromBackupKey,
                    ])
                    #expect(actual.fileProtection == .complete)
                    #expect(actual.isExcludedFromBackup == true)
                    _ = seen.withLock { $0.insert(child.lastPathComponent) }
                }
            } catch {
                throw .storageFailure
            }
        }
        func controller() throws -> RustPactVault {
            try RustPactVault(
                directory: directory.path,
                storage: slots,
                protectFiles: check,
                cancelAuthorization: {}
            )
        }
        let vault = try controller()
        #expect(try await vault.perform(.create).keyGeneration == 1)
        #expect(try await vault.perform(.setLabel("Example label")).label == "Example label")
        #expect(try await vault.perform(.verifyRecipientSeed).keyGeneration == 1)
        #expect(try await vault.perform(.rotateDataKey).keyGeneration == 2)
        try vault.lock()
        let reopened = try controller()
        let status = try await reopened.perform(.unlock)
        #expect(status == VaultStatus(keyGeneration: 2, label: "Example label"))
        try reopened.lock()
        let names = seen.withLock { $0 }
        #expect(
            names.isSuperset(of: [
                "vault.sqlite3", "vault.sqlite3-wal", "vault.sqlite3-shm", "vault.lock",
            ])
        )
    }
}
