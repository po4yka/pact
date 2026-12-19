// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Foundation
    import PactCoreFFI
    import PactPlatform
    import Security
    import Synchronization

    /// The application is the only writer. A Keychain update selects the
    /// new file after its data is on disk. The old key cannot open that file.
    nonisolated struct DeviceJournal: TrialJournal {
        static let maximum = 4 * 1024 * 1024
        private static let access = Mutex(())
        private static let process = UUID().uuidString
        private let account: String

        init(account: String = "requests-v1") {
            self.account = account
        }

        func bootID() -> String {
            DeviceBootClock.read()?.bootID ?? Self.process
        }

        func load() throws -> Data {
            try Self.access.withLock { _ in
                try read(directory: VaultDirectory.prepare(), anchor: item.read())
            }
        }

        func commit(expected: Data, next: Data) throws {
            guard (1...Self.maximum).contains(next.count) else { throw TrialFailure.rejected }
            guard TrialSessionHolder.hasDevicePasscode() else { throw TrialFailure.unavailable }
            try Self.access.withLock { _ in
                let directory = try VaultDirectory.prepare()
                var anchor = try item.read()
                var current = try read(directory: directory, anchor: anchor)
                defer { current.resetBytes(in: current.startIndex..<current.endIndex) }
                guard current == expected else { throw TrialFailure.stale }
                if anchor == nil {
                    anchor = Data([0])
                    try item.add(Data([0]))
                }
                let slot: UInt8 = anchor?.first == 1 ? 2 : 1
                let key = SymmetricKey(size: .bits256)
                guard let data = try AES.GCM.seal(next, using: key).combined else {
                    throw TrialFailure.unavailable
                }
                let target = file(directory, slot: slot)
                try data.write(to: target, options: [.atomic, .completeFileProtection])
                try directory.protectFiles()
                let handle = try FileHandle(forWritingTo: target)
                try handle.synchronize()
                try handle.close()
                var pointer = Data([slot])
                defer { pointer.resetBytes(in: 0..<pointer.count) }
                unsafe key.withUnsafeBytes { unsafe pointer.append(contentsOf: $0) }
                try item.replace(pointer)
            }
        }

        private var item: DeviceItem { DeviceItem(account: account) }

        private func file(_ directory: VaultDirectory, slot: UInt8) -> URL {
            directory.location.appending(path: "\(account)-\(slot).sealed")
        }

        private func read(directory: VaultDirectory, anchor: Data?) throws -> Data {
            guard let anchor else {
                let names = try FileManager.default.contentsOfDirectory(
                    atPath: directory.location.path
                )
                guard !names.contains(where: { $0.hasPrefix(account + "-") }) else {
                    throw TrialFailure.unavailable
                }
                return Data()
            }
            if anchor == Data([0]) { return Data() }
            guard anchor.count == 33, let slot = anchor.first, slot == 1 || slot == 2 else {
                throw TrialFailure.rejected
            }
            let target = file(directory, slot: slot)
            let length = try target.resourceValues(forKeys: [.fileSizeKey]).fileSize
            guard let length, (29...(Self.maximum + 28)).contains(length) else {
                throw TrialFailure.rejected
            }
            let data = try Data(contentsOf: target)
            guard data.count == length else { throw TrialFailure.rejected }
            return try Self.open(data, key: anchor.dropFirst())
        }

        static func open(_ data: Data, key: Data) throws -> Data {
            let box = try AES.GCM.SealedBox(combined: data)
            return try AES.GCM.open(box, using: SymmetricKey(data: key))
        }
    }

    /// Device-bound key material and wrapped Secure Enclave handles.
    nonisolated struct DeviceItem {
        let account: String

        private var query: [CFString: Any] {
            [
                kSecClass: kSecClassGenericPassword,
                kSecAttrService: "dev.po4yka.pact.trial.identity",
                kSecAttrAccount: account,
                kSecAttrSynchronizable: false,
                kSecUseDataProtectionKeychain: true,
            ]
        }

        func read() throws -> Data? {
            var item = query
            item[kSecReturnAttributes] = true
            item[kSecReturnData] = true
            item[kSecMatchLimit] = kSecMatchLimitOne
            var result: CFTypeRef?
            let code = unsafe SecItemCopyMatching(item as CFDictionary, &result)
            if code == errSecItemNotFound { return nil }
            guard code == errSecSuccess, let attributes = result as? [CFString: Any],
                attributes[kSecAttrAccessible] as? String
                    == kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly as String,
                attributes[kSecAttrSynchronizable] as? Bool == false,
                let data = attributes[kSecValueData] as? Data,
                (1...(256 * 1024)).contains(data.count)
            else { throw TrialFailure.unavailable }
            return data
        }

        func add(_ data: Data) throws {
            var item = query
            item[kSecAttrAccessible] = kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
            item[kSecValueData] = data
            guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else {
                throw TrialFailure.unavailable
            }
        }

        func replace(_ data: Data) throws {
            let change = [kSecValueData: data]
            guard SecItemUpdate(query as CFDictionary, change as CFDictionary) == errSecSuccess
            else {
                throw TrialFailure.outcomeUnknown
            }
        }
    }
#endif
