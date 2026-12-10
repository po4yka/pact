// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import PactCoreFFI

/// Prepares the private parent and verifies the protection of files that SQLite creates.
public struct VaultDirectory: Sendable {
    /// The fixed directory that the trusted native adapter passes to Rust.
    public let location: URL

    private init(location: URL) {
        self.location = location
    }

    /// Applies Complete protection and excludes the directory and its files from backup.
    public static func prepare() throws(PactCoreError) -> VaultDirectory {
        try prepare(named: "vault")
    }

    #if PACT_EXCHANGE
        /// The admission trial must keep its protected vault when another trial starts.
        public static func prepareAdmission() throws(PactCoreError) -> VaultDirectory {
            try prepare(named: "admission-vault")
        }
    #endif

    private static func prepare(named name: String) throws(PactCoreError) -> VaultDirectory {
        do {
            let support = try FileManager.default.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
            return try prepare(in: support.appending(path: name, directoryHint: .isDirectory))
        } catch {
            throw .storageFailure
        }
    }

    static func prepare(in directory: URL) throws(PactCoreError) -> VaultDirectory {
        do {
            try FileManager.default.createDirectory(
                at: directory,
                withIntermediateDirectories: true,
                attributes: [.protectionKey: FileProtectionType.complete]
            )
            try protect(directory, isDirectory: true)
            let vault = VaultDirectory(location: directory)
            try vault.protectFiles()
            return vault
        } catch {
            throw .storageFailure
        }
    }

    /// Called with the database connection open, also after creation of its WAL and SHM.
    public func protectFiles() throws(PactCoreError) {
        do {
            let files = try FileManager.default.contentsOfDirectory(
                at: location,
                includingPropertiesForKeys: nil
            )
            for file in files {
                try Self.protect(file, isDirectory: false)
            }
        } catch {
            throw .storageFailure
        }
    }

    private static func protect(_ url: URL, isDirectory: Bool) throws {
        let kind = try url.resourceValues(forKeys: [
            .isDirectoryKey, .isRegularFileKey, .isSymbolicLinkKey,
        ])
        guard kind.isSymbolicLink == false,
            (isDirectory ? kind.isDirectory : kind.isRegularFile) == true
        else { throw PactCoreError.storageFailure }
        try FileManager.default.setAttributes(
            [.protectionKey: FileProtectionType.complete],
            ofItemAtPath: url.path
        )
        var target = url
        var protection = URLResourceValues()
        protection.isExcludedFromBackup = true
        try target.setResourceValues(protection)
        target.removeAllCachedResourceValues()
        let actual = try target.resourceValues(forKeys: [
            .fileProtectionKey, .isExcludedFromBackupKey,
        ])
        guard actual.fileProtection == .complete, actual.isExcludedFromBackup == true
        else { throw PactCoreError.storageFailure }
    }
}
