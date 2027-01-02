// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The tests of the request flow use the review and result fixtures of the
/// fake core (`UITestFakeCore` in the application target). A debug build
/// selects them with the launch arguments `-PactUITestReview <fixture>` and
/// `-PactUITestResult <fixture>`. Each test attaches a screenshot of each
/// screen state, so that a person can review the screens.
nonisolated final class RequestFlowUITests: XCTestCase, RequestFlowTesting {
    override func setUp() {
        continueAfterFailure = false
    }

    override func tearDown() {
        MainActor.assumeIsolated { XCUIDevice.shared.appearance = .light }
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
        let protection = XCUIDevice.shared.hinge == nil ? 3 : 8
        let app = launch(
            review: "claim",
            extra: ["-PactUITestInputProtection", String(protection)]
        )
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        capture(app, name: "review-claim")
        let approve = app.buttons["review.decision.approve"]
        scrollTo(approve, in: app)
        approve.tap()
        let confirm = app.buttons["confirm.approve"]
        XCTAssertTrue(app.buttons["confirm.cancel"].waitForExistence(timeout: Self.timeout))
        scrollTo(confirm, in: app)
        XCTAssertTrue(confirm.waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(confirm.isEnabled)
        capture(app, name: "sheet-protected")
        waitUntilEnabled(confirm, timeout: TimeInterval(protection + 3))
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
        XCTAssertTrue(text(app, "Authorization canceled").exists)
        XCTAssertTrue(text(app, "Pact sent no answer.").exists)
        capture(app, name: "failure-cancelled")
        app.buttons["Review again"].tap()
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        let decline = app.buttons["review.decision.decline"]
        scrollTo(decline, in: app)
        XCTAssertTrue(decline.isHittable)
    }

    /// The deadline of an interactive request shows the whole minutes that remain and changes
    /// each minute while the review stays open (docs/DESIGN.md §3.3, §6 item 4). The text says
    /// "1 minute" from 119 s to 60 s before the deadline, so the test has 40 s to read it, also
    /// under a sanitizer.
    @MainActor
    func testTheDeadlineTextChangesWhileTheReviewIsOpen() throws {
        let app = launch(review: "claim", extra: ["-PactUITestDeadline", "100"])
        let deadline = element(app, "review.deadline")
        XCTAssertTrue(deadline.waitForExistence(timeout: Self.timeout))
        XCTAssertEqual(deadline.label, "The request ends in 1 minute")
        let changed = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "label == %@", "The request ends in less than 1 minute"),
            object: deadline
        )
        XCTAssertEqual(XCTWaiter().wait(for: [changed], timeout: 70), .completed, deadline.label)
    }

    /// "Review again" shows only while the deadline is valid (docs/DESIGN.md §5.2.3 item 5).
    /// The failure stays on the screen when the deadline passes, so the button must go away
    /// without a new input. "Done" stays.
    @MainActor
    func testReviewAgainGoesAwayWhenTheDeadlinePasses() throws {
        let app = launch(review: "cancelStep2", extra: ["-PactUITestDeadline", "45"])
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        try approve(app)
        XCTAssertTrue(element(app, "flow.failure").waitForExistence(timeout: Self.timeout))
        let reviewAgain = app.buttons["Review again"]
        XCTAssertTrue(
            reviewAgain.waitForExistence(timeout: Self.timeout),
            "The failure did not offer Review again before the deadline"
        )
        let gone = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "exists == false"),
            object: reviewAgain
        )
        XCTAssertEqual(XCTWaiter().wait(for: [gone], timeout: 60), .completed)
        XCTAssertTrue(app.buttons["flow.failure.done"].exists)
    }

    /// VoiceOver reads the section headers of the review and of the result as headings, so that
    /// a user can move from section to section with the heading rotor (docs/DESIGN.md §7). A
    /// section header of a `List` gets the header trait from the system, so the views add no
    /// trait. The test keeps this behavior. It runs in the plan `PactVoiceOver`
    /// (`voiceover.sh`), not in the default plan.
    @MainActor
    func testVoiceOverReadsTheSectionHeadersAsHeadings() throws {
        addTeardownBlock { @MainActor in
            let voiceOver = XCUIDevice.shared.voiceOverService
            if voiceOver.isEnabled { _ = try? voiceOver.disable() }
        }
        let review = launch(review: "claim")
        XCTAssertTrue(element(review, "review.header").waitForExistence(timeout: Self.timeout))
        try assertVoiceOverReadsHeadings(["Terms", "Before you decide"])
        let voiceOver = XCUIDevice.shared.voiceOverService
        try voiceOver.disable()
        review.terminate()
        let result = launch(result: "resultVerified")
        XCTAssertTrue(element(result, "result.fact.0").waitForExistence(timeout: Self.timeout))
        try assertVoiceOverReadsHeadings(["Facts"])
    }

    /// Turns on VoiceOver and moves forward from the first element until VoiceOver read each
    /// of `titles`. Each title must be read as a heading.
    @MainActor
    private func assertVoiceOverReadsHeadings(
        _ titles: [String],
        file: StaticString = #filePath,
        line: UInt = #line
    ) throws {
        let voiceOver = XCUIDevice.shared.voiceOverService
        try voiceOver.enable()
        var utterances = [(try? voiceOver.currentSpeech())?.utterance].compactMap { $0 }
        func read(_ title: String) -> String? {
            utterances.first { $0 == title || $0.hasPrefix(title + " ") }
        }
        while utterances.count < 40, titles.contains(where: { read($0) == nil }) {
            utterances.append(try voiceOver.moveForward().utterance)
        }
        for title in titles {
            let utterance = read(title)
            XCTAssertNotNil(
                utterance,
                "VoiceOver did not read \(title): \(utterances)",
                file: file,
                line: line
            )
            XCTAssertTrue(
                utterance?.localizedCaseInsensitiveContains("heading") == true,
                "VoiceOver did not read \(title) as a heading: \(utterances)",
                file: file,
                line: line
            )
        }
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
    func testExpiryDismissesAnOpenConfirmationWithoutASignature() throws {
        let app = launch(review: "claim", extra: ["-PactUITestDeadline", "25"])
        try approveOpeningTheSheet(app)
        let done = app.buttons["flow.failure.done"]
        XCTAssertTrue(done.waitForExistence(timeout: 35))
        XCTAssertTrue(done.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout))
        XCTAssertFalse(app.buttons["confirm.approve"].exists)
        XCTAssertFalse(app.buttons["review.decision.decline"].exists)
        XCTAssertTrue(app.staticTexts["The request expired"].exists)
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
            XCTAssertEqual(element(app, "result.decision").exists, !hasHeadline, fixture)
            capture(app, name: "result-\(fixture)")
            app.terminate()
        }
    }
}
