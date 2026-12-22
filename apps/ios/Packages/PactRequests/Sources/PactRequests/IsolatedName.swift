// SPDX-License-Identifier: MPL-2.0

import Foundation

extension String {
    /// The name in a bidirectional isolate. A name with right-to-left letters then does not change
    /// the order of the text around it, for example the digits of a fingerprint.
    var isolated: String { "\u{2068}" + self + "\u{2069}" }

    /// The displayed form of a remote verification method. For a witness, the Rust core gives
    /// `name · fingerprint` as one text. The name then gets an isolate.
    var isolatedWitness: String {
        guard let separator = range(of: " · ", options: .backwards) else { return self }
        return String(self[..<separator.lowerBound]).isolated + self[separator.lowerBound...]
    }
}
