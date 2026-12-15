// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing
import UIKit

@testable import PactDesign

@Suite struct StatusContentTests {
    @Test func aRejectionTakesPriorityWithoutReorderingFacts() throws {
        let attention = try #require(sampleResultFacts.last)
        let rejection = TrustStatePresentation.revoked.content
        #expect(FactList.priorityIssue(in: sampleResultFacts) == attention)
        #expect(FactList.priorityIssue(in: sampleResultFacts + [rejection]) == rejection)
        #expect(FactList.priorityIssue(in: [TrustStatePresentation.verified.content]) == nil)
        #expect(FactList.priorityIssue(in: []) == nil)
    }

    @Test func theDetailLineIsOptional() {
        let content = StatusContent(
            role: .rejected,
            symbolName: "xmark.octagon.fill",
            label: "Revoked"
        )
        #expect(content.detail == nil)
        #expect(String(localized: content.label) == "Revoked")
    }

    @Test func theInitializerKeepsEachPart() throws {
        let content = StatusContent(
            role: .attention,
            symbolName: "clock.arrow.circlepath",
            label: "Data may be out of date",
            detail: "The last check was 3 days ago."
        )
        #expect(content.role == .attention)
        #expect(content.symbolName == "clock.arrow.circlepath")
        #expect(String(localized: content.label) == "Data may be out of date")
        let detail = try #require(content.detail)
        #expect(String(localized: detail) == "The last check was 3 days ago.")
    }

    /// A misspelled symbol name shows no symbol. The label stays, but the row
    /// loses one of its two signals.
    @Test(arguments: TrustStatePresentation.allCases.map(\.content) + sampleResultFacts)
    func eachSampleSymbolExists(content: StatusContent) {
        #expect(UIImage(systemName: content.symbolName) != nil, "\(content.symbolName)")
    }

    /// docs/DESIGN.md §4: a fact that Pact did not verify does not use the
    /// `verified` role.
    @Test func theUnverifiedSampleFactDoesNotUseTheVerifiedRole() throws {
        let fact = try #require(
            sampleResultFacts.first { String(localized: $0.label) == "A fresh check is necessary" }
        )
        #expect(fact.role == .attention)
    }

    @Test func eachSampleFactHasItsOwnLabel() {
        let labels = sampleResultFacts.map { String(localized: $0.label) }
        #expect(Set(labels).count == labels.count)
    }
}
