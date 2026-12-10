// SPDX-License-Identifier: MPL-2.0

import Darwin
import ExchangeBindings
import Foundation

nonisolated struct MissingInput: Error {}

nonisolated struct Files: Sendable {
    let transport: URL
    let journal: URL

    init() throws {
        transport = try Self.directory(.cachesDirectory)
        let parent = try Self.directory(.applicationSupportDirectory)
        for old in try FileManager.default.contentsOfDirectory(
            at: parent,
            includingPropertiesForKeys: nil
        ) where UUID(uuidString: old.lastPathComponent) != nil {
            try FileManager.default.removeItem(at: old)
        }
        journal = try Self.protect(
            parent.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        )
        try removePackets()
    }

    private static func directory(_ location: FileManager.SearchPathDirectory) throws -> URL {
        let manager = FileManager.default
        let url = try manager.url(
            for: location,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        ).appending(path: "Exchange", directoryHint: .isDirectory)
        return try protect(url)
    }

    private static func protect(_ directory: URL) throws -> URL {
        var url = directory
        try FileManager.default.createDirectory(
            at: url,
            withIntermediateDirectories: true,
            attributes: [.protectionKey: FileProtectionType.complete]
        )
        let original = try url.resourceValues(forKeys: [.isDirectoryKey, .isSymbolicLinkKey])
        guard original.isDirectory == true, original.isSymbolicLink == false else {
            throw ExchangeError.Storage
        }
        var protection = URLResourceValues()
        protection.isExcludedFromBackup = true
        try url.setResourceValues(protection)
        url.removeAllCachedResourceValues()
        let attributes = try url.resourceValues(forKeys: [
            .fileProtectionKey, .isExcludedFromBackupKey,
        ])
        guard attributes.isExcludedFromBackup == true, attributes.fileProtection == .complete else {
            throw ExchangeError.Storage
        }
        return url
    }

    func verifyJournal() throws {
        let files = try FileManager.default.contentsOfDirectory(
            at: journal,
            includingPropertiesForKeys: nil
        )
        guard !files.isEmpty else { throw ExchangeError.Storage }
        for file in files {
            let attributes = try file.resourceValues(forKeys: [
                .isRegularFileKey, .isSymbolicLinkKey, .fileProtectionKey,
            ])
            guard attributes.isRegularFile == true, attributes.isSymbolicLink == false,
                attributes.fileProtection == .complete
            else { throw ExchangeError.Storage }
        }
    }

    func read(_ input: Input) throws -> Data {
        let url = transport.appending(path: input.name)
        let bytes = try Self.read(url, limit: input.limit)
        if input != .digest { try FileManager.default.removeItem(at: url) }
        return bytes
    }

    enum Input {
        case packet, admissionPacket, digest

        var name: String {
            switch self {
            case .packet, .admissionPacket: "in"
            case .digest: "apk"
            }
        }

        var limit: Int {
            switch self {
            case .packet: 262_144
            case .admissionPacket: 70_000
            case .digest: 32
            }
        }
    }

    static func read(_ url: URL, limit: Int) throws -> Data {
        let descriptor = unsafe open(url.path, O_RDONLY | O_NOFOLLOW | O_NONBLOCK)
        guard descriptor >= 0 else {
            if errno == ENOENT { throw MissingInput() }
            throw ExchangeError.Storage
        }
        let handle = FileHandle(fileDescriptor: descriptor, closeOnDealloc: true)
        defer { try? handle.close() }
        var info = stat()
        guard unsafe fstat(descriptor, &info) == 0, info.st_mode & S_IFMT == S_IFREG,
            info.st_size > 0, info.st_size <= limit,
            let data = try handle.read(upToCount: limit + 1), data.count == info.st_size
        else { throw ExchangeError.Storage }
        return data
    }

    func stage(_ packet: Data) throws {
        guard (1...Input.packet.limit).contains(packet.count) else { throw ExchangeError.Storage }
        try packet.write(
            to: journal.appending(path: "packet"),
            options: [.withoutOverwriting, .completeFileProtection]
        )
    }

    func publish() throws {
        let source = journal.appending(path: "packet").path
        let target = transport.appending(path: "out").path
        guard unsafe rename(source, target) == 0 else { throw ExchangeError.Storage }
    }

    func removeOutput() throws {
        try remove("out")
    }

    func removePackets() throws {
        for name in ["in", "out", "apk"] { try remove(name) }
    }

    private func remove(_ name: String) throws {
        let path = transport.appending(path: name).path
        if unsafe unlink(path) != 0, errno != ENOENT { throw ExchangeError.Storage }
    }
}
