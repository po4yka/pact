// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import SwiftUI
import Testing

@testable import PactRequests

/// The accessibility elements that SwiftUI gives to VoiceOver. The tree of XCUITest cannot prove
/// that an element is hidden, because it also lists the hidden children of a button.
@MainActor
@Suite struct InboxAccessibilityTests {
    @Test func theProbeSeesAnImageThatIsNotHidden() throws {
        #expect(try accessibilityLabels(of: Image(systemName: "chevron.forward")) == ["Forward"])
    }

    /// VoiceOver reads the title and the deadline as one element, and the direction not at all.
    @Test func theDirectionOfTheIncomingCardIsHidden() throws {
        let cards = InboxCards(
            model: InboxModel(session: FakeRequestSession()),
            directory: nil,
            contact: "Paired device",
            now: snapshotNow,
            onCancel: {}
        )
        let labels = try accessibilityLabels(
            of: cards.incomingCard(sampleReview(terms: .contactCheck))
        )
        #expect(labels.count == 2, "\(labels)")
        #expect(labels.first?.hasPrefix("Contact check from") == true, "\(labels)")
        #expect(labels.first?.contains("The request ends") == true, "\(labels)")
        #expect(
            labels.last?.hasPrefix("Review the request. Contact check from") == true,
            "\(labels)"
        )
    }
}
