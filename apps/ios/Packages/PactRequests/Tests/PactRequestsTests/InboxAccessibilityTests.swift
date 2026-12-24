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

    @Test func theChevronOfTheIncomingRowIsHidden() throws {
        let screen = InboxScreen(
            model: InboxModel(session: FakeRequestSession()),
            onEndSession: nil,
            now: snapshotNow
        )
        let labels = try accessibilityLabels(
            of: screen.incomingLabel(sampleReview(terms: .contactCheck))
        )
        #expect(labels.count == 2, "\(labels)")
        #expect(labels.first?.hasPrefix("Contact check from") == true, "\(labels)")
        #expect(!labels.contains("Forward"), "\(labels)")
    }
}
