// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreBindings
import Testing

struct OperationCompatibilityTests {
    @Test func guidanceMatchesTheCommonCases() throws {
        let file = URL(filePath: #filePath).deletingLastPathComponent()
            .appending(path: "../../../../../../crates/pact-test-vectors/vectors/lifecycle.txt")
            .standardized
        let rows = try String(contentsOf: file, encoding: .utf8)
            .split(whereSeparator: \.isNewline).filter { !$0.hasPrefix("#") }
        let stages: [OperationStage] = [
            .draft, .prepared, .awaitingAuthorization, .committed,
            .awaitingDelivery, .awaitingReview, .awaitingReply, .completed,
            .declined, .cancelled, .expired, .revoked, .suspended, .outcomeUnknown,
        ]
        try #require(rows.count == stages.count)
        for (row, stage) in zip(rows, stages) {
            let expected = row.replacingOccurrences(of: "_", with: "")
            let next = try operationGuidance(stage: stage)
            #expect("\(stage)|\(next)".uppercased() == expected)
        }
    }
}
