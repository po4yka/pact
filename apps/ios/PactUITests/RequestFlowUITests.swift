// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The tests of the request flow use the review and result fixtures of the
/// fake core (`UITestFakeCore` in the application target). A debug build
/// selects them with the launch arguments `-PactUITestReview <fixture>` and
/// `-PactUITestResult <fixture>`. Each test attaches a screenshot of each
/// screen state, so that a person can review the screens.
nonisolated final class RequestFlowUITests: XCTestCase, RequestFlowTesting {
    @MainActor
    override func setUp() async throws {
        continueAfterFailure = false
    }

    @MainActor
    override func tearDown() async throws {
        XCUIDevice.shared.appearance = .light
    }

    @MainActor
    func testASpoofedRequestShowsNotVerifiedAndTheUserDeclinesIt() throws {
        let app = launch(review: "spoofed")
        let header = element(app, "review.header")
        XCTAssertTrue(header.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "Not verified").exists)
        XCTAssertTrue(text(app, "Unknown device").exists)
        capture(app, name: "review-spoofed")
        let decline = app.buttons["review.decision.decline"]
        scrollTo(decline, in: app)
        decline.tap()
        XCTAssertFalse(app.sheets.firstMatch.exists)
        XCTAssertTrue(element(app, "flow.committed").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "You declined this request").exists)
        capture(app, name: "committed-declined")
    }

    @MainActor
    func testApprovingAClaimNeedsTheSheetAndAWait() throws {
        let app = launch(review: "claim", extra: ["-PactUITestInputProtection", "3"])
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        capture(app, name: "review-claim")
        let approve = app.buttons["review.decision.approve"]
        scrollTo(approve, in: app)
        approve.tap()
        let confirm = app.buttons["confirm.approve"]
        XCTAssertTrue(confirm.waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(confirm.isEnabled)
        capture(app, name: "sheet-protected")
        try waitUntilEnabled(confirm, timeout: 6)
        capture(app, name: "sheet-enabled")
        confirm.tap()
        XCTAssertTrue(element(app, "flow.committed").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "You approved this request").exists)
        capture(app, name: "committed-approved")
        app.buttons["Done"].tap()
        XCTAssertTrue(element(app, "flow.closed").waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(app.buttons["review.decision.approve"].exists)
    }

    @MainActor
    func testTwoPromptsShowTheSecondStep() throws {
        let app = launch(review: "twoPrompts")
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        capture(app, name: "review-two-prompts")
        try approve(app)
        XCTAssertTrue(text(app, "Step 2 of 2").waitForExistence(timeout: Self.timeout))
        capture(app, name: "progress-step-2")
        XCTAssertTrue(element(app, "flow.committed").waitForExistence(timeout: Self.timeout))
    }

    @MainActor
    func testCancellingStepTwoSentNoAnswerAndReviewAgainGoesBack() throws {
        let app = launch(review: "cancelStep2")
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        try approve(app)
        XCTAssertTrue(element(app, "flow.failure").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "Authorization cancelled").exists)
        XCTAssertTrue(text(app, "Pact sent no answer.").exists)
        capture(app, name: "failure-cancelled")
        app.buttons["Review again"].tap()
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        let decline = app.buttons["review.decision.decline"]
        scrollTo(decline, in: app)
        XCTAssertTrue(decline.isHittable)
    }

    /// "Done" on a failure closes the flow: the decision bar does not come back.
    @MainActor
    func testDoneOnAFailureClosesTheFlow() throws {
        let app = launch(review: "cancelStep2")
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        try approve(app)
        XCTAssertTrue(element(app, "flow.failure").waitForExistence(timeout: Self.timeout))
        let done = app.buttons["flow.failure.done"]
        scrollTo(done, in: app)
        done.tap()
        XCTAssertTrue(element(app, "flow.closed").waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(app.buttons["review.decision.approve"].exists)
        XCTAssertFalse(app.buttons["review.decision.decline"].exists)
    }

    /// A status view is a container, so it has the edges of the cards (docs/DESIGN.md §3.1).
    /// The accessibility frame of a text in a row is the frame of the row, so the snapshots, not
    /// this test, show that the names in the header align with the text in the cards.
    @MainActor
    func testTheStatusViewHasTheEdgesOfTheCards() throws {
        let configurations = [
            Configuration(name: "en"),
            Configuration(name: "en-ax", largeText: true),
        ]
        for configuration in configurations {
            let app = launch(review: "claim", configuration)
            let trust = element(app, "review.trust")
            XCTAssertTrue(trust.waitForExistence(timeout: Self.timeout))
            let card = app.cells.containing(.any, identifier: "review.question").firstMatch
            XCTAssertTrue(card.exists, configuration.name)
            let label = "\(configuration.name): trust \(trust.frame), card \(card.frame)"
            XCTAssertEqual(trust.frame.minX, card.frame.minX, accuracy: 1, "leading, \(label)")
            XCTAssertEqual(trust.frame.maxX, card.frame.maxX, accuracy: 1, "trailing, \(label)")
            app.terminate()
        }
    }

    @MainActor
    func testEachFailureShowsItsTitle() throws {
        let titles = [
            ("lockedOut", "Authorization is locked"),
            ("expired", "The request expired"),
            ("outcomeUnknown", "Result unknown"),
        ]
        for (fixture, title) in titles {
            let app = launch(review: fixture)
            XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
            try approve(app)
            XCTAssertTrue(element(app, "flow.failure").waitForExistence(timeout: Self.timeout))
            XCTAssertTrue(text(app, title).exists, title)
            capture(app, name: "failure-\(fixture)")
            app.terminate()
        }
    }

    @MainActor
    func testOnlyAnAttentionOrRejectedResultHasAHeadline() throws {
        let expected = [
            ("resultVerified", false), ("resultAttention", true), ("resultRejected", true),
            ("resultDeferred", false), ("resultDeclined", false),
        ]
        for (fixture, hasHeadline) in expected {
            let app = launch(result: fixture)
            XCTAssertTrue(element(app, "result.fact.0").waitForExistence(timeout: Self.timeout))
            XCTAssertEqual(element(app, "result.headline").exists, hasHeadline, fixture)
            capture(app, name: "result-\(fixture)")
            app.terminate()
        }
    }
}
