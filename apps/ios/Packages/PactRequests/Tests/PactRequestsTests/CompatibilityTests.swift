// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Testing

@testable import PactRequests

struct CompatibilityTests {
    private func rows(_ file: String, width: Int) throws -> [[String]] {
        let url = URL(filePath: #filePath)
            .deletingLastPathComponent()
            .appending(path: "../../../../../../crates/pact-test-vectors/vectors/\(file).txt")
            .standardized
        let text = try String(contentsOf: url, encoding: .utf8)
        let cases = text.split(whereSeparator: \.isNewline).filter { !$0.hasPrefix("#") }
        try #require(!cases.isEmpty)
        return try cases.map { line in
            let values = line.split(separator: "|", omittingEmptySubsequences: false).map(
                String.init
            )
            try #require(values.count == width)
            return values
        }
    }

    @Test func paymentPreviewsMatchTheCoreCases() async throws {
        for fields in try rows("payments", width: 8) {
            var draft = PaymentDraft()
            draft.amount = fields[0]
            draft.currency = fields[1]
            draft.beneficiary = fields[2]
            draft.account = fields[3]
            draft.purpose = fields[4]
            switch fields[5] {
            case "ok":
                let preview = try await draft.localPreview()
                #expect(preview.amount == fields[6])
                #expect(preview.currencyCode == draft.currency)
                #expect(preview.payeeName == draft.beneficiary)
                #expect(preview.account == fields[7])
                #expect(preview.purpose == draft.purpose)
            case "malformed":
                await #expect(throws: PactCoreError.malformedInput) {
                    try await draft.localPreview()
                }
            case "unsupported":
                await #expect(throws: PactCoreError.unsupportedCapability) {
                    try await draft.localPreview()
                }
            default:
                Issue.record("Unknown payment outcome")
            }
        }
    }

    @Test func deadlineLabelsMatchTheCoreCases() throws {
        let end = Date(timeIntervalSince1970: 300)
        for fields in try rows("deadlines", width: 3) {
            let elapsed = try #require(Double(fields[0]))
            let now = Date(timeIntervalSince1970: elapsed / 1000)
            var text = DeadlineText.interactiveText(until: end, now: now)
            text.locale = Locale(identifier: "en")
            #expect(String(localized: text) == fields[2])
        }
    }
}
