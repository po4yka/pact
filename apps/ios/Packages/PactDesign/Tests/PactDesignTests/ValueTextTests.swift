// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing

@testable import PactDesign

struct ValueTextTests {
    @Test func anArabicRegionShowsTheDigitsOfTheOtherPhone() {
        let locale = Locale(identifier: "ar_EG").latinDigits
        #expect(locale.language.languageCode == .arabic)
        #expect(12.formatted(.number.locale(locale)) == "12")
        let english = Locale(identifier: "en_US")
        #expect(english.latinDigits == english)
    }

    @Test func onlyARightToLeftLanguageIsolatesAValue() {
        #expect("12ab 34".inValueOrder(rightToLeft: true) == "\u{2068}12ab 34\u{2069}")
        #expect("12ab 34".inValueOrder(rightToLeft: false) == "12ab 34")
        #expect("".inValueOrder(rightToLeft: true) == "")
    }

    @Test func eachLineHasItsOwnIsolate() {
        #expect(
            "A\n\n1 2".inValueOrder(rightToLeft: true)
                == "\u{2068}A\u{2069}\n\n\u{2068}1 2\u{2069}"
        )
    }
}
