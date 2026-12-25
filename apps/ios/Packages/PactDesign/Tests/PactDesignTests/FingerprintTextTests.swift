// SPDX-License-Identifier: MPL-2.0

import Testing

@testable import PactDesign

struct FingerprintTextTests {
    private let core = "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"

    @Test(arguments: [8, 4, 2])
    func eachLineHasWholeGroupsOfFour(groups: Int) {
        let lines = core.fingerprintLines(of: groups).split(separator: "\n")
        #expect(lines.count == 16 / groups)
        for line in lines {
            #expect(line.split(separator: " ").map(\.count) == Array(repeating: 4, count: groups))
        }
        #expect(core.fingerprintLines(of: groups).fingerprintCode == core.fingerprintCode)
    }

    @Test func theFourRowsHaveAllCharactersInOrder() {
        #expect(core.fingerprintRows.map(\.count) == [16, 16, 16, 16])
        #expect(core.fingerprintRows.joined() == core.fingerprintCode)
    }

    @Test func theLinesKeepTheOrderOfTheCode() {
        #expect(
            core.fingerprintLines(of: 8).hasPrefix("2abb 36f1 76f5 4a93 9dff 487d 7f9d 6ac1\n52d0")
        )
        #expect("".fingerprintLines(of: 8) == "")
        #expect("12345".fingerprintLines(of: 8) == "1234 5")
    }
}
