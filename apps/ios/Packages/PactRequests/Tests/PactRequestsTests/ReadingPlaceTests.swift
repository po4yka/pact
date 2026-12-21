// SPDX-License-Identifier: MPL-2.0

import Testing

@testable import PactRequests

@MainActor
struct ReadingPlaceTests {
    @Test func intermediateWidthsKeepTheRowFromTheOriginalDisplay() {
        let rows = ReadingPlace.Rows()
        rows.visible = [.transfer, .freshness, .deadline]
        rows.resize()
        rows.visible = [.question, .start]
        rows.resize()
        #expect(rows.pending == .deadline)
        rows.finishResize()
        #expect(rows.pending == nil)
        rows.resize()
        #expect(rows.pending == .start)
    }

    @Test func eachComparisonHasItsOwnPosition() {
        let first = ReadingPlace.Rows()
        first.visible = [.code(6), .code(4), .code(5)]
        first.resize()
        #expect(first.pending == .code(4))
        let second = ReadingPlace.Rows()
        second.resize()
        #expect(second.pending == nil)
    }
}
