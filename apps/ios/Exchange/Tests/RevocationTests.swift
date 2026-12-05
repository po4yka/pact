// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing

@testable import Stage

nonisolated struct RevocationTests {
    private let day = Date(timeIntervalSince1970: 1_735_689_600)

    @Test
    func cacheLifetimeAndAgeCanOnlyShortenTheDeadline() throws {
        let capped = try response("public, max-age=86401")
        let effective = try Revocations.effectiveTime(capped, started: day, ended: day)
        #expect(effective == 1_735_689_600)
        let cached = try response("max-age=60", age: "10")
        let timestamp = try Revocations.effectiveTime(cached, started: day, ended: day)
        #expect(timestamp + 86_400 == 1_735_689_650)
        #expect(throws: InvalidStatus.self) {
            try Revocations.effectiveTime(
                cached,
                started: day,
                ended: day.addingTimeInterval(50)
            )
        }
        let later = day.addingTimeInterval(86_400)
        #expect(throws: InvalidStatus.self) {
            try Revocations.effectiveTime(capped, started: later, ended: later)
        }
    }

    @Test(arguments: [
        "public", "max-age=0", "max-age=+30", "max-age=40, max-age=60",
        "max-age=18446744073709551616", "max-age=100, no-cache",
    ])
    func missingOrAmbiguousLifetimeFails(_ control: String) throws {
        let http = try response(control)
        #expect(throws: InvalidStatus.self) {
            try Revocations.effectiveTime(http, started: day, ended: day)
        }
    }

    @Test
    func invalidAgeAndFutureDatesFail() throws {
        let invalidAge = try response("max-age=60", age: "-1")
        #expect(throws: InvalidStatus.self) {
            try Revocations.effectiveTime(invalidAge, started: day, ended: day)
        }
        let future = try response("max-age=60")
        let earlier = day.addingTimeInterval(-1)
        #expect(throws: InvalidStatus.self) {
            try Revocations.effectiveTime(future, started: earlier, ended: earlier)
        }
    }

    private func response(_ control: String, age: String? = nil) throws -> HTTPURLResponse {
        var headers = ["Date": "Wed, 01 Jan 2025 00:00:00 GMT", "Cache-Control": control]
        headers["Age"] = age
        return try #require(
            HTTPURLResponse(
                url: URL.temporaryDirectory,
                statusCode: 200,
                httpVersion: nil,
                headerFields: headers
            )
        )
    }
}
