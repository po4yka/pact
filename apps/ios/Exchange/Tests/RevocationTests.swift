// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing

@testable import Stage

nonisolated struct RevocationTests {
    private let day = Date(timeIntervalSince1970: 1_735_689_600)

    @Test
    func ageDoesNotResetAndLifetimeIsPreservedForRust() throws {
        let http = try response("public, max-age=86401", age: "10")
        let effective = try Revocations.effectiveTime(http, started: day, ended: day)
        #expect(effective.issued == 1_735_689_590)
        #expect(effective.maxAge == 86_401)
        let later = day.addingTimeInterval(30)
        let olderDate = try Revocations.effectiveTime(http, started: later, ended: later)
        #expect(olderDate.issued == 1_735_689_600)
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
