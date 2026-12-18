// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// The text form of a capsule (ADR-038, candidate): `pact1:` and the
/// unpadded base64url of the bytes. The share sheet sends it as plain text.
public nonisolated enum CapsuleText {
    /// The prefix of each Pact message.
    public static let prefix = "pact1:"
    /// The longest text that the application reads, white space included.
    public static let maximumLength = 64 * 1024

    /// The text of `bytes`.
    public static func encode(_ bytes: Data) -> String {
        prefix
            + bytes.base64EncodedString()
            .replacing("+", with: "-")
            .replacing("/", with: "_")
            .replacing("=", with: "")
    }

    /// The bytes of a pasted text, or `nil` when the text is not a Pact
    /// message. The length check comes first and counts the white space
    /// around the text. Only the URL alphabet is accepted.
    public static func decode(_ text: String) -> Data? {
        guard text.utf16.count <= maximumLength else { return nil }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix(prefix) else { return nil }
        let body = trimmed.dropFirst(prefix.count)
        guard !body.isEmpty else { return nil }
        let alphabet = Set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_")
        let unpadded = body.prefix { $0 != "=" }
        let padding = body.dropFirst(unpadded.count)
        guard unpadded.allSatisfy(alphabet.contains),
            padding.allSatisfy({ $0 == "=" }),
            padding.isEmpty || (unpadded.count + padding.count) % 4 == 0
        else { return nil }
        var standard = String(unpadded).replacing("-", with: "+").replacing("_", with: "/")
        let remainder = standard.count % 4
        guard remainder != 1 else { return nil }
        if remainder > 0 { standard += String(repeating: "=", count: 4 - remainder) }
        return Data(base64Encoded: standard)
    }
}
