// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// The capsule that the share extension gives to Pact (ADR-056). A new one
/// replaces a capsule that Pact did not take yet.
public nonisolated enum SharedCapsule {
    /// The file in the App Group, or `nil` when the build has no App Group.
    public static var file: URL? {
        FileManager.default.containerURL(
            forSecurityApplicationGroupIdentifier: "group.dev.po4yka.pact"
        )?.appending(path: "shared.pact")
    }

    /// The largest capsule file that Pact reads.
    public static let maximumLength = 68 * 1024

    /// Writes only the encrypted capsule of `text`. Returns false, and writes
    /// nothing, when the text does not have exactly one capsule of a permitted length.
    public static func save(_ text: String, to file: URL) throws -> Bool {
        guard let capsule = CapsuleText.decode(text), capsule.count <= maximumLength
        else { return false }
        try capsule.write(to: file, options: [.atomic, .completeFileProtection])
        var file = file
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        do { try file.setResourceValues(values) } catch {
            try? FileManager.default.removeItem(at: file)
            throw error
        }
        return true
    }
}
