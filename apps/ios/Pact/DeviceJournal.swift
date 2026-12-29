// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Foundation
    import LocalAuthentication
    import PactCoreFFI
    import PactPlatform
    import Security
    import Synchronization

    /// The only interactive step. The Keychain opens a separate wrapping key
    /// before Rust starts. Its service has no access to the production vault.
    nonisolated final class JournalUnlock: Sendable {
        private let account: String
        private let storage: KeychainSecureStorage

        init(reason: String, account: String = "requests-v1") {
            self.account = account
            storage = KeychainSecureStorage(
                service: "dev.po4yka.pact.trial.journal.\(account)",
                promptReason: reason
            )
        }

        func cancel() { storage.cancelAuthorization() }

        func open() throws -> DeviceJournal {
            if try !storage.contains(.vaultDekA) {
                if let previous = try DeviceItem(account: account).read(),
                    !DeviceJournal.legacy(previous)
                {
                    throw TrialFailure.unavailable
                }
                var secret = Data()
                defer { secret.resetBytes(in: 0..<secret.count) }
                unsafe SymmetricKey(size: .bits256).withUnsafeBytes {
                    unsafe secret.append(contentsOf: $0)
                }
                _ = try storage.protect(.vaultDekA, policy: .userPresence, secret: secret)
            }
            guard var bytes = try storage.open(.vaultDekA, policy: .userPresence) else {
                throw TrialFailure.unavailable
            }
            defer { bytes.resetBytes(in: 0..<bytes.count) }
            let journal = DeviceJournal(account: account, wrappingKey: SymmetricKey(data: bytes))
            try journal.upgrade()
            return journal
        }
    }

    /// The application is the only writer. A Keychain update selects the
    /// new file after its data is on disk. The old key cannot open that file.
    nonisolated final class DeviceJournal: TrialJournal {
        static let maximum = 4 * 1024 * 1024
        private static let access = Mutex(())
        private static let process = UUID().uuidString
        private let account: String

        private let wrappingKey: Mutex<SymmetricKey?>

        init(account: String, wrappingKey: SymmetricKey) {
            self.account = account
            self.wrappingKey = Mutex(wrappingKey)
        }

        func close() { wrappingKey.withLock { $0 = nil } }

        private func key() throws -> SymmetricKey {
            guard let key = wrappingKey.withLock({ $0 }) else { throw TrialFailure.cancelled }
            return key
        }

        static func legacy(_ anchor: Data) -> Bool {
            anchor == Data([0]) || (anchor.count == 33 && (anchor.first == 1 || anchor.first == 2))
        }

        /// Authenticate the old file first. A single Keychain update migrates
        /// its slot and key. A retry can read either complete version.
        func upgrade() throws {
            try Self.access.withLock { _ in
                guard var old = try item.read(), Self.legacy(old) else { return }
                defer { old.resetBytes(in: 0..<old.count) }
                var verified = try read(directory: VaultDirectory.prepare(), anchor: old)
                defer { verified.resetBytes(in: 0..<verified.count) }
                try item.replace(wrap(old))
            }
        }

        private func wrap(_ anchor: Data) throws -> Data {
            guard let sealed = try AES.GCM.seal(anchor, using: key()).combined else {
                throw TrialFailure.unavailable
            }
            return sealed
        }

        private func anchor() throws -> Data? {
            let key = try key()
            guard let data = try item.read() else { return nil }
            guard data.count == 29 || data.count == 61 else { throw TrialFailure.rejected }
            return try AES.GCM.open(AES.GCM.SealedBox(combined: data), using: key)
        }

        func bootID() -> String {
            DeviceBootClock.read()?.bootID ?? Self.process
        }

        func load() throws -> Data {
            try Self.access.withLock { _ in
                let anchor = try anchor()
                return try read(directory: VaultDirectory.prepare(), anchor: anchor)
            }
        }

        func commit(expected: Data, next: Data) throws {
            guard (1...Self.maximum).contains(next.count) else { throw TrialFailure.rejected }
            guard TrialSessionHolder.hasDevicePasscode() else { throw TrialFailure.unavailable }
            try Self.access.withLock { _ in
                let directory = try VaultDirectory.prepare()
                var anchor = try anchor()
                var current = try read(directory: directory, anchor: anchor)
                defer { current.resetBytes(in: current.startIndex..<current.endIndex) }
                guard current == expected else { throw TrialFailure.stale }
                if anchor == nil {
                    anchor = Data([0])
                    try item.add(wrap(Data([0])))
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
                try item.replace(wrap(pointer))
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

        func read() throws -> Data? { try find()?.data }

        /// Refuses an item of an App Group, because the share extension can write one (ADR-056).
        private func find() throws -> (data: Data, reference: Data)? {
            let context = LAContext()
            context.interactionNotAllowed = true
            defer { context.invalidate() }
            var item = query
            item[kSecUseAuthenticationContext] = context
            item[kSecReturnAttributes] = true
            item[kSecReturnData] = true
            item[kSecReturnPersistentRef] = true
            item[kSecMatchLimit] = kSecMatchLimitOne
            var result: CFTypeRef?
            let code = unsafe SecItemCopyMatching(item as CFDictionary, &result)
            if code == errSecItemNotFound { return nil }
            guard code == errSecSuccess, let attributes = result as? [CFString: Any],
                (attributes[kSecAttrAccessGroup] as? String)?.hasPrefix("group.") != true,
                let reference = attributes[kSecValuePersistentRef] as? Data,
                attributes[kSecAttrAccessible] as? String
                    == kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly as String,
                attributes[kSecAttrSynchronizable] as? Bool == false,
                let data = attributes[kSecValueData] as? Data,
                (1...(256 * 1024)).contains(data.count)
            else { throw TrialFailure.unavailable }
            return (data, reference)
        }

        func add(_ data: Data) throws {
            var item = query
            item[kSecAttrAccessible] = kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
            item[kSecValueData] = data
            guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else {
                throw TrialFailure.unavailable
            }
        }

        /// Changes only the item that `find` accepted. A search would also change an equal item in
        /// the App Group and give it the new data.
        func replace(_ data: Data) throws {
            guard let reference = try find()?.reference else { throw TrialFailure.outcomeUnknown }
            let context = LAContext()
            context.interactionNotAllowed = true
            defer { context.invalidate() }
            let selector: [CFString: Any] = [
                kSecValuePersistentRef: reference,
                kSecUseDataProtectionKeychain: true,
                kSecUseAuthenticationContext: context,
            ]
            let change = [kSecValueData: data]
            guard SecItemUpdate(selector as CFDictionary, change as CFDictionary) == errSecSuccess
            else {
                throw TrialFailure.outcomeUnknown
            }
        }
    }
#endif
