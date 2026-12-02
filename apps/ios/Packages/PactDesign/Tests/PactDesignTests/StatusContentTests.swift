// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing
import UIKit

@testable import PactDesign

@Suite struct StatusContentTests {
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

    /// The rows of the candidate table of docs/DESIGN.md §3.2.
    @Test(
        arguments: [
            (
                CandidateTrustState.verified, StatusRole.verified, "checkmark.seal.fill",
                "Verified in person"
            ),
            (.unverified, .attention, "questionmark.circle", "Not verified"),
            (.changePending, .attention, "arrow.triangle.2.circlepath", "Change of keys proposed"),
            (.stale, .attention, "clock.arrow.circlepath", "Data may be out of date"),
            (.suspended, .attention, "pause.circle", "Paused on this device"),
            (.revoked, .rejected, "xmark.octagon.fill", "Revoked"),
            (
                .recoveryPending, .attention, "arrow.triangle.2.circlepath",
                "New keys in verification"
            ),
        ]
    )
    func theSampleDataAgreesWithTheCandidateTable(
        state: CandidateTrustState,
        role: StatusRole,
        symbolName: String,
        label: String
    ) {
        let content = state.content
        #expect(content.role == role)
        #expect(content.symbolName == symbolName)
        #expect(String(localized: content.label) == label)
    }

    @Test func theSampleDataHasOneRowForEachTrustState() {
        #expect(CandidateTrustState.allCases.count == 7)
    }

    /// A misspelled symbol name shows no symbol. The label stays, but the row
    /// loses one of its two signals.
    @Test(arguments: CandidateTrustState.allCases.map(\.content) + sampleResultFacts)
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
