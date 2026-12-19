// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import LocalAuthentication
    import PactCoreFFI
    import PactPlatform
    import Security
    import Testing

    @testable import Pact

    nonisolated struct DeviceJournalTests {
        @Test func emptyAndOversizeUpdatesFailBeforeStorage() {
            let journal = DeviceJournal(account: UUID().uuidString)
            for count in [0, DeviceJournal.maximum + 1] {
                #expect(throws: TrialFailure.rejected) {
                    try journal.commit(expected: Data(), next: Data(count: count))
                }
            }
        }

        @Test func theJournalRejectsStaleWritesAndCorruptRecords() throws {
            let account = UUID().uuidString
            let journal = DeviceJournal(account: account)
            let secret = Data(repeating: 42, count: 100)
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
            #expect(try DeviceJournal(account: account).load() == secret)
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
