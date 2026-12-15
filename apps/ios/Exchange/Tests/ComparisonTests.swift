// SPDX-License-Identifier: MPL-2.0

import Testing

@testable import Stage

struct ComparisonTests {
    @Test
    func theFullFingerprintKeepsEveryRepeatedGroup() {
        let groups = Array(repeating: "00abcdef", count: 15) + ["fedcba00"]
        let code = groups.joined(separator: " ")
        #expect(Fingerprint.groups(code) == groups)
        #expect(Fingerprint.groups(code).joined(separator: " ") == code)
    }

    @Test
    func eachDiscHalfStaysVisibleDuringTransferAndComparisonOnly() {
        #expect(Step.idle.comparisonPhase == 0)
        #expect(Step.offer.comparisonPhase == 1)
        #expect(Step.firstCode("00abcdef").comparisonPhase == 1)
        #expect(Step.introduction.comparisonPhase == 2)
        #expect(Step.secondCode("fedcba00").comparisonPhase == 2)
        #expect(Step.paired.comparisonPhase == nil)
    }
}
