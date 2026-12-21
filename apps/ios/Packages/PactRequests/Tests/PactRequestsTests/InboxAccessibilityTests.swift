// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import SwiftUI
import Testing
import UIKit

@testable import PactRequests

/// The accessibility elements that SwiftUI gives to VoiceOver. The tree of XCUITest cannot prove
/// that an element is hidden, because it also lists the hidden children of a button.
@MainActor
@Suite struct InboxAccessibilityTests {
    /// SwiftUI makes no accessibility elements while no accessibility client runs. The function has
    /// no suspension point, so no other test of the main actor sees the changed state.
    private func labels(of view: some View) throws -> [String] {
        let library = unsafe dlopen("/usr/lib/libAccessibility.dylib", RTLD_NOW)
        guard let read = unsafe dlsym(library, "_AXSAutomationEnabled"),
            let write = unsafe dlsym(library, "_AXSSetAutomationEnabled")
        else {
            Issue.record("The accessibility library has no automation switch")
            return []
        }
        let isEnabled = unsafe unsafeBitCast(read, to: (@convention(c) () -> Int32).self)
        let setEnabled = unsafe unsafeBitCast(write, to: (@convention(c) (Int32) -> Void).self)
        let previous = isEnabled()
        setEnabled(1)
        defer { setEnabled(previous) }
        let host = UIHostingController(rootView: view)
        let hosted = try #require(host.view)
        hosted.frame = CGRect(x: 0, y: 0, width: 440, height: 200)
        hosted.layoutIfNeeded()
        let elements = try #require(hosted.accessibilityElements as? [NSObject])
        return elements.compactMap(\.accessibilityLabel)
    }

    @Test func theProbeSeesAnImageThatIsNotHidden() throws {
        #expect(try labels(of: Image(systemName: "chevron.forward")) == ["Forward"])
    }

    @Test func theChevronOfTheIncomingRowIsHidden() throws {
        let screen = InboxScreen(
            model: InboxModel(session: FakeRequestSession()),
            onEndSession: nil,
            now: snapshotNow
        )
        let labels = try labels(of: screen.incomingLabel(sampleReview(terms: .contactCheck)))
        #expect(labels.count == 2, "\(labels)")
        #expect(labels.first?.hasPrefix("Contact check from") == true, "\(labels)")
        #expect(!labels.contains("Forward"), "\(labels)")
    }
}
