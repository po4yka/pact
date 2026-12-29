// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactHandover
import Testing
@testable import PactRequests

struct RevocationTextTests {
    @Test func onlyCanonicalBoundedEventsAreAccepted() {
        let bytes = Data(repeating: 254, count: 8192)
        let text = RevocationText.encode(bytes)
        #expect(RevocationText.decode(text) == bytes)
        #expect(RevocationText.decode(CapsuleText.encode(bytes)) == nil)
        #expect(RevocationText.decode(text + "=") == nil)
        #expect(RevocationText.decode(RevocationText.encode(Data(count: 8193))) == nil)
        #expect(RevocationText.decode("pact-revoke1:") == nil)
    }
}
