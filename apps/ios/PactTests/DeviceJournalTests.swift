// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Foundation
    import LocalAuthentication
    import PactCoreFFI
    import PactPlatform
    import Security
    import Testing

    @testable import Pact

    nonisolated struct DeviceJournalTests {
        @Test func emptyAndOversizeUpdatesFailBeforeStorage() {
            let journal = DeviceJournal(
                account: UUID().uuidString,
                wrappingKey: SymmetricKey(size: .bits256)
            )
            for count in [0, DeviceJournal.maximum + 1] {
                #expect(throws: TrialFailure.rejected) {
                    try journal.commit(expected: Data(), next: Data(count: count))
                }
            }
        }

        @Test func aClosedJournalCannotReadTheAnchorOrOpenAnotherSession() throws {
            let account = UUID().uuidString
            let journal = DeviceJournal(account: account, wrappingKey: SymmetricKey(size: .bits256))
            journal.close()
            #expect(throws: TrialFailure.cancelled) { try journal.load() }
            let access = JournalUnlock(reason: "Test", account: account)
            access.cancel()
            #expect(throws: PactCoreError.locked) { try access.open() }
        }

        @Test func theJournalRejectsWrongKeysAndChangedCiphertext() throws {
            let input = Data("approval".utf8)
            let key = Data(repeating: 11, count: 32)
            let box = try AES.GCM.seal(input, using: SymmetricKey(data: key))
            var encrypted = try #require(box.combined)
            #expect(try DeviceJournal.open(encrypted, key: key) == input)
            #expect(throws: (any Error).self) {
                try DeviceJournal.open(encrypted, key: Data(repeating: 12, count: 32))
            }
            encrypted[encrypted.startIndex] ^= 1
            #expect(throws: (any Error).self) { try DeviceJournal.open(encrypted, key: key) }
        }

        #if targetEnvironment(simulator)
            private func canProtectDirectory() throws -> Bool {
                let manager = FileManager.default
                let probe = manager.temporaryDirectory.appending(path: UUID().uuidString)
                let protection: [FileAttributeKey: Any] = [
                    .protectionKey: FileProtectionType.complete
                ]
                try manager.createDirectory(
                    at: probe,
                    withIntermediateDirectories: true,
                    attributes: protection
                )
                defer { try? manager.removeItem(at: probe) }
                try manager.setAttributes(protection, ofItemAtPath: probe.path)
                return try probe.resourceValues(forKeys: [.fileProtectionKey]).fileProtection
                    == .complete
            }
        #endif

        private func checkUpgrade(account: String, key: SymmetricKey, secret: Data) throws {
            let journal = DeviceJournal(account: account, wrappingKey: key)
            let other = DeviceJournal(account: account, wrappingKey: SymmetricKey(size: .bits256))
            #expect(throws: (any Error).self) { try other.load() }
            let item = DeviceItem(account: account)
            let wrapped = try #require(try item.read())
            let legacy = try AES.GCM.open(AES.GCM.SealedBox(combined: wrapped), using: key)
            try item.replace(legacy)
            #expect(throws: TrialFailure.rejected) { try journal.load() }
            try journal.upgrade()
            #expect(try journal.load() == secret)
            #expect(try item.read()?.count == 61)
        }

        /// The share extension can write to the Keychain through the App Group (ADR-056).
        @Test func anItemOfTheAppGroupIsNotTheIdentity() throws {
            guard unsafe LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
            else { return }
            let account = UUID().uuidString
            let query: [CFString: Any] = [
                kSecClass: kSecClassGenericPassword,
                kSecAttrService: "dev.po4yka.pact.trial.identity",
                kSecAttrAccount: account,
                kSecAttrSynchronizable: false,
                kSecUseDataProtectionKeychain: true,
            ]
            defer { SecItemDelete(query as CFDictionary) }
            var foreign = query
            foreign[kSecAttrAccessGroup] = "group.dev.po4yka.pact"
            var added = foreign
            added[kSecAttrAccessible] = kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
            added[kSecValueData] = Data([9])
            try #require(SecItemAdd(added as CFDictionary, nil) == errSecSuccess)
            let item = DeviceItem(account: account)
            #expect(throws: TrialFailure.unavailable) { try item.read() }

            try item.add(Data([1]))
            try? item.replace(Data([2]))
            foreign[kSecReturnData] = true
            var value: CFTypeRef?
            #expect(unsafe SecItemCopyMatching(foreign as CFDictionary, &value) == errSecSuccess)
            #expect(value as? Data == Data([9]))
        }

        @Test func theJournalRejectsStaleWritesAndCorruptRecords() throws {
            let account = UUID().uuidString
            let key = SymmetricKey(size: .bits256)
            let journal = DeviceJournal(account: account, wrappingKey: key)
            let secret = Data(repeating: 42, count: 100)
            #if targetEnvironment(simulator)
                if try !canProtectDirectory() {
                    #expect(throws: PactCoreError.storageFailure) { try journal.load() }
                    #expect(try DeviceItem(account: account).read() == nil)
                    return
                }
            #endif
            let directory = try VaultDirectory.prepare().location
            let first = directory.appending(path: "\(account)-1.sealed")
            let second = directory.appending(path: "\(account)-2.sealed")
            defer {
                try? FileManager.default.removeItem(at: first)
                try? FileManager.default.removeItem(at: second)
                let query: [CFString: Any] = [
                    kSecClass: kSecClassGenericPassword,
                    kSecAttrService: "dev.po4yka.pact.trial.identity",
                    kSecAttrAccount: account,
                    kSecUseDataProtectionKeychain: true,
                ]
                SecItemDelete(query as CFDictionary)
            }
            #expect(try journal.load().isEmpty)
            guard unsafe LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
            else {
                #expect(throws: TrialFailure.unavailable) {
                    try journal.commit(expected: Data(), next: secret)
                }
                return
            }
            try journal.commit(expected: Data(), next: secret)
            #expect(try DeviceJournal(account: account, wrappingKey: key).load() == secret)
            try checkUpgrade(account: account, key: key, secret: secret)
            #expect(try Data(contentsOf: first).range(of: secret) == nil)
            #expect(throws: TrialFailure.stale) {
                try journal.commit(expected: Data(), next: secret)
            }
            try journal.commit(expected: secret, next: Data([1]))
            try Data(contentsOf: first).write(to: second)
            #expect(throws: (any Error).self) { try journal.load() }
        }
    }
#endif
