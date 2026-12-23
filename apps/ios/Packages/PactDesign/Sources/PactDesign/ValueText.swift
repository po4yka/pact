// SPDX-License-Identifier: MPL-2.0

import Foundation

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
    /// isolate, so that the layout does not change the order of its parts.
    public nonisolated func inValueOrder(
        rightToLeft: Bool = Locale.Language(
            identifier: Bundle.main.preferredLocalizations.first ?? "en"
        ).characterDirection == .rightToLeft
    ) -> String {
        rightToLeft && !isEmpty ? "\u{2068}\(self)\u{2069}" : self
    }
}
