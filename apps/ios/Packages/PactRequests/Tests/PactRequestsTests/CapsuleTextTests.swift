// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing

@testable import PactRequests

/// The vectors are the vectors of the Android `CapsuleTextTest`, so that
/// both applications read the same texts.
@Suite struct CapsuleTextTests {
    @Test func theTextIsThePrefixAndUnpaddedBase64Url() {
        #expect(CapsuleText.encode(Data([0xFB, 0xFF, 0xFE, 0x01])) == "pact1:-__-AQ")
    }

    @Test func aCapsuleSurvivesARoundTrip() {
        let bytes = Data((0..<300).map { UInt8($0 % 256) })
        #expect(CapsuleText.decode(CapsuleText.encode(bytes)) == bytes)
    }

    @Test func whiteSpaceAtBothEndsIsRemoved() {
        #expect(CapsuleText.decode(" \n pact1:AQID \t\n") == Data([1, 2, 3]))
    }

    @Test(arguments: ["AQID", "see pact1:AQID", "PACT1:AQID", "pact:AQID"])
    func textWithoutThePrefixIsRejected(text: String) {
        #expect(CapsuleText.decode(text) == nil)
    }

    @Test(arguments: ["pact1:", "pact1:AQ ID", "pact1:AQ+D", "pact1:AQ/D", "pact1:A", "pact1:*@#"])
    func emptyAndBrokenPayloadsAreRejected(text: String) {
        #expect(CapsuleText.decode(text) == nil)
    }

    @Test func correctPaddingIsAccepted() {
        #expect(CapsuleText.decode("pact1:AQ==") == Data([1]))
        #expect(CapsuleText.decode("pact1:AQ=") == nil)
    }

    @Test func anOversizeTextIsRejectedBeforeItIsDecoded() {
        let body = String(repeating: "A", count: CapsuleText.maximumLength)
        #expect(CapsuleText.decode("pact1:" + body) == nil)
    }

    @Test func theLimitIncludesTheWhiteSpaceAroundTheText() {
        let text = "pact1:AQID"
        let padding = String(repeating: " ", count: CapsuleText.maximumLength - text.count)
        #expect(CapsuleText.decode(text + padding) == Data([1, 2, 3]))
        #expect(CapsuleText.decode(text + padding + " ") == nil)
    }
}
