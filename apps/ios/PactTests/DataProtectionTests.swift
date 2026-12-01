// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing

/// The default Data Protection class of the application is Complete
/// (docs/ARCHITECTURE.md §13.4).
///
/// On the iOS 27 simulator, with the entitlement, a new file has the class
/// Complete Until First User Authentication: the simulator does not show the
/// default class. Thus the test depends on the destination. On a simulator,
/// it reads the simulated entitlements that Xcode puts into the executable.
/// On a device, it reads the class of new files.
@Suite struct DataProtectionTests {
    #if targetEnvironment(simulator)
        @Test func theExecutableHasTheEntitlementForTheCompleteDefaultClass() throws {
            let executable = try #require(Bundle.main.executableURL)
            let bytes = try [UInt8](Data(contentsOf: executable))
            let section = try #require(
                MachOSection.contents(segment: "__TEXT", section: "__entitlements", in: bytes)
            )
            let entitlements = try PropertyListDecoder().decode(
                SimulatedEntitlements.self,
                from: Data(section)
            )
            #expect(entitlements.defaultDataProtection == "NSFileProtectionComplete")
        }
    #else
        @Test func aNewFileWithoutAnExplicitClassHasTheClassComplete() throws {
            let manager = FileManager.default
            let support = try manager.url(
                for: .applicationSupportDirectory,
                in: .userDomainMask,
                appropriateFor: nil,
                create: true
            )
            // A new directory, so that the class of a directory from an
            // earlier installation has no effect on the result.
            let directory = support.appending(path: "data-protection-\(UUID().uuidString)")
            defer { try? manager.removeItem(at: directory) }
            try manager.createDirectory(at: directory, withIntermediateDirectories: false)

            let foundationFile = directory.appending(path: "foundation")
            try Data([1]).write(to: foundationFile)
            #expect(try Self.protection(of: foundationFile) == .complete)

            // The Rust core creates its files with POSIX calls, not with
            // Foundation.
            let posixFile = directory.appending(path: "posix")
            let descriptor = unsafe open(posixFile.path, O_CREAT | O_EXCL | O_WRONLY, 0o600)
            try #require(descriptor >= 0)
            close(descriptor)
            #expect(try Self.protection(of: posixFile) == .complete)
        }

        private static func protection(of file: URL) throws -> URLFileProtection? {
            try file.resourceValues(forKeys: [.fileProtectionKey]).fileProtection
        }
    #endif
}

#if targetEnvironment(simulator)
    /// The one entitlement that the simulator test reads. The decoder ignores
    /// the other entitlements.
    private struct SimulatedEntitlements: Decodable {
        let defaultDataProtection: String?

        enum CodingKeys: String, CodingKey {
            case defaultDataProtection = "com.apple.developer.default-data-protection"
        }
    }
#endif

/// Finds a section of a thin 64-bit Mach-O file. It reads the bytes with
/// bounds checks only, so it needs no unsafe pointer.
enum MachOSection {
    private static let magic64: UInt32 = 0xFEED_FACF
    private static let segment64: UInt32 = 0x19
    private static let headerSize = 32
    private static let segmentHeaderSize = 72
    private static let sectionHeaderSize = 80

    static func contents(segment: String, section: String, in bytes: [UInt8]) -> ArraySlice<UInt8>?
    {
        guard let magic = uint32(bytes, 0), magic == magic64, let count = uint32(bytes, 16) else {
            return nil
        }
        var offset = headerSize
        for _ in 0..<count {
            guard let command = uint32(bytes, offset), let size = uint32(bytes, offset + 4),
                size > 0
            else { return nil }
            if command == segment64, name(bytes, offset + 8) == segment {
                return find(section, segmentAt: offset, in: bytes)
            }
            offset += Int(size)
        }
        return nil
    }

    private static func find(_ section: String, segmentAt offset: Int, in bytes: [UInt8])
        -> ArraySlice<UInt8>?
    {
        guard let count = uint32(bytes, offset + 64) else { return nil }
        for index in 0..<Int(count) {
            let header = offset + segmentHeaderSize + index * sectionHeaderSize
            // A header out of bounds ends the search, so a bad count cannot
            // make a long loop.
            guard let found = name(bytes, header) else { return nil }
            guard found == section else { continue }
            // A bad size or offset fails the lookup; it does not trap.
            guard let size = uint64(bytes, header + 40), let length = Int(exactly: size),
                let start = uint32(bytes, header + 48)
            else { return nil }
            let (end, overflow) = Int(start).addingReportingOverflow(length)
            guard !overflow, end <= bytes.count else { return nil }
            return bytes[Int(start)..<end]
        }
        return nil
    }

    private static func name(_ bytes: [UInt8], _ offset: Int) -> String? {
        guard offset >= 0, offset + 16 <= bytes.count else { return nil }
        let field = bytes[offset..<offset + 16].prefix { $0 != 0 }
        return String(bytes: field, encoding: .ascii)
    }

    private static func uint32(_ bytes: [UInt8], _ offset: Int) -> UInt32? {
        guard offset >= 0, offset + 4 <= bytes.count else { return nil }
        return (0..<4).reduce(UInt32(0)) { $0 | UInt32(bytes[offset + $1]) << (8 * $1) }
    }

    private static func uint64(_ bytes: [UInt8], _ offset: Int) -> UInt64? {
        guard let low = uint32(bytes, offset), let high = uint32(bytes, offset + 4) else {
            return nil
        }
        return UInt64(high) << 32 | UInt64(low)
    }
}
