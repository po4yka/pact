// SPDX-License-Identifier: MPL-2.0

import Foundation
import Testing

@testable import PactDesign

@Suite struct TrustStatePresentationTests {
    /// The rows of the table in docs/DESIGN.md §3.2.
    @Test(
        arguments: [
            (
                TrustStatePresentation.verified, StatusRole.verified, "checkmark.seal.fill",
                "Verified in person"
            ),
            (.unverified, .neutral, "questionmark.circle", "Not verified"),
            (.changePending, .attention, "arrow.triangle.2.circlepath", "Change proposed"),
            (.stale, .attention, "clock.arrow.circlepath", "Key data may be out of date"),
            (.suspended, .neutral, "pause.circle", "Paused on this device"),
            (.revoked, .rejected, "xmark.octagon.fill", "Revoked"),
            (
                .recoveryPending, .attention, "arrow.triangle.2.circlepath",
                "New keys waiting for verification"
            ),
        ]
    )
    func eachStateHasTheRowOfTheTable(
        state: TrustStatePresentation,
        role: StatusRole,
        symbolName: String,
        label: String
    ) {
        let content = state.content
        #expect(content.role == role)
        #expect(content.symbolName == symbolName)
        #expect(String(localized: content.label) == label)
    }

    @Test func thereIsOneCaseForEachTrustStateOfTheArchitecture() {
        #expect(TrustStatePresentation.allCases.count == 7)
    }

    /// docs/DESIGN.md §2.1: only a verified fact uses the verified role.
    @Test func onlyTheVerifiedStateUsesTheVerifiedRole() {
        let verified = TrustStatePresentation.allCases.filter { $0.role == .verified }
        #expect(verified == [.verified])
    }

    /// The label comes from the String Catalog of the package, not from the
    /// key as a fallback. A key that the catalog does not have returns the
    /// marker value.
    @Test(arguments: TrustStatePresentation.allCases)
    func eachLabelIsInTheStringCatalog(state: TrustStatePresentation) {
        let key = state.label.key
        let missing = "\u{FFFD}missing"
        let value = Bundle.module.localizedString(forKey: key, value: missing, table: nil)
        #expect(value != missing, "\(key)")
    }

    @Test func eachStateHasItsOwnLabel() {
        let labels = TrustStatePresentation.allCases.map { String(localized: $0.label) }
        #expect(Set(labels).count == labels.count)
    }
}
