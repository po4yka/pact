// SPDX-License-Identifier: MPL-2.0

public import Foundation

extension Locale {
    /// This locale with the digits 0 to 9. A number or a date that a person
    /// compares on two phones then looks the same on both (docs/DESIGN.md §6.1).
    public nonisolated var latinDigits: Locale {
        guard numberingSystem.identifier != "latn" else { return self }
        var components = Locale.Components(locale: self)
        components.numberingSystem = Locale.NumberingSystem("latn")
        return Locale(components: components)
    }
}

extension String {
    /// A code, a fingerprint, an identifier or a value of a request, for a
    /// text of its own. In a right-to-left language it is in a first-strong
    /// isolate, so that the layout does not change the order of its parts. A
    /// newline ends an isolate, so each line has its own.
    public nonisolated func inValueOrder(
        rightToLeft: Bool = Locale.Language(
            identifier: Bundle.main.preferredLocalizations.first ?? "en"
        ).characterDirection == .rightToLeft
    ) -> String {
        guard rightToLeft else { return self }
        return split(separator: "\n", omittingEmptySubsequences: false)
            .map { $0.isEmpty ? "" : "\u{2068}\($0)\u{2069}" }
            .joined(separator: "\n")
    }
}

/// A number in a text has the digits of the other phone.
public nonisolated func inLatinDigits(_ text: LocalizedStringResource) -> LocalizedStringResource {
    var result = text
    result.locale = result.locale.latinDigits
    return result
}
