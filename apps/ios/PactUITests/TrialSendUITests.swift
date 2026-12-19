// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The send screen of the trial path (ADR-038) after the explanation
/// before the first send. The audits of the send screen and of the
/// explanation are in `TrialInboxUITests`.
nonisolated final class TrialSendUITests: XCTestCase, RequestFlowTesting {
    override func setUp() async throws {
        continueAfterFailure = false
    }

    /// "Continue" of the explanation before the first send closes the sheet
    /// and opens the share sheet: the action of the shared
    /// `ConfirmationSheet` runs before its dismissal. The next "Send" opens
    /// the share sheet with no explanation. A tap above the share sheet
    /// closes it.
    @MainActor
    func testContinueOnTheExplanationOpensTheShareSheet() throws {
        let app = launch(FlowConfiguration(name: "en"), extra: ["-PactUITestTrial", "paired"])
        let check = element(app, "inbox.sendContactCheck")
        XCTAssertTrue(check.waitForExistence(timeout: Self.timeout))
        check.tap()
        let action = element(app, "send.action")
        XCTAssertTrue(action.waitForExistence(timeout: Self.timeout))
        action.tap()
        let proceed = element(app, "send.explanation.action")
        XCTAssertTrue(proceed.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(proceed.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout))
        proceed.tap()
        XCTAssertTrue(proceed.waitForNonExistence(timeout: Self.timeout))
        let share = app.otherElements["ActivityListView"]
        XCTAssertTrue(share.waitForExistence(timeout: Self.timeout))
        capture(app, name: "trial-share-after-continue")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap()
        XCTAssertTrue(share.waitForNonExistence(timeout: Self.timeout))
        action.tap()
        XCTAssertTrue(share.waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(proceed.exists)
    }
}
