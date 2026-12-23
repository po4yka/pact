// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The accessibility audits of the request flow: each screen in English and Russian, at the
/// default and the largest accessibility text size, and in dark mode.
nonisolated final class RequestFlowAuditUITests: XCTestCase, RequestFlowTesting {
    override func setUp() {
        continueAfterFailure = false
    }

    override func tearDown() {
        MainActor.assumeIsolated { XCUIDevice.shared.appearance = .light }
    }

    /// Each text of the terms and the decline button are taller at the
    /// accessibility size XXL than at the default size, so they follow
    /// Dynamic Type.
    @MainActor
    func testTheTermsGrowWithTheTextSize() throws {
        let labels = [
            "Terms", "Amount", "Payee", "Account", "Purpose", "Nino Beridze",
            "GE29 NB00 0000 0101 9049 17",
        ]
        let identifiers = Self.measuredDynamicTypeReports.subtracting(["terms.title"]).sorted()
        var heights: [String: CGFloat] = [:]
        var app = launch(review: "claim")
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        for label in labels {
            let item = app.staticTexts[label]
            scrollTo(item, in: app)
            heights[label] = item.frame.height
        }
        for identifier in identifiers {
            let item = element(app, identifier)
            scrollTo(item, in: app)
            heights[identifier] = item.frame.height
        }
        let decline = app.buttons["review.decision.decline"]
        scrollTo(decline, in: app)
        let declineHeight = decline.frame.height
        app.terminate()
        app = launch(review: "claim", Configuration(name: "en-ax", largeText: true))
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        for label in labels {
            let item = app.staticTexts[label]
            scrollTo(item, in: app)
            XCTAssertGreaterThan(item.frame.height, (heights[label] ?? 0) * 1.5, label)
        }
        for identifier in identifiers {
            let item = element(app, identifier)
            scrollTo(item, in: app)
            XCTAssertGreaterThan(item.frame.height, (heights[identifier] ?? 0) * 1.5, identifier)
        }
        let largeDecline = app.buttons["review.decision.decline"]
        scrollTo(largeDecline, in: app)
        XCTAssertGreaterThan(largeDecline.frame.height, declineHeight * 1.5)
    }

    @MainActor
    func testAuditEnglish() throws {
        try auditEachScreen(Configuration(name: "en"))
    }

    @MainActor
    func testAuditRussian() throws {
        try auditEachScreen(Configuration(name: "ru", russian: true))
    }

    @MainActor
    func testAuditEnglishLargeText() throws {
        try auditEachScreen(Configuration(name: "en-ax", largeText: true))
    }

    @MainActor
    func testAuditRussianLargeText() throws {
        try auditEachScreen(Configuration(name: "ru-ax", russian: true, largeText: true))
    }

    @MainActor
    func testAuditEnglishDark() throws {
        try auditEachScreen(Configuration(name: "en-dark", dark: true))
    }

    @MainActor
    func testAuditRussianDark() throws {
        try auditEachScreen(Configuration(name: "ru-dark", russian: true, dark: true))
    }

    /// Audits the review, the sheet, the committed answer, a failure and a
    /// result. The progress screen shows for 0.3 s only, so it has no audit.
    @MainActor
    private func auditEachScreen(_ configuration: Configuration) throws {
        let prefix = configuration.name
        var app = launch(review: "claim", configuration)
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        capture(app, name: "\(prefix)-review")
        try audit(app)
        try openTheSheetAtTheTop(app)
        let confirm = app.buttons["confirm.approve"]
        capture(app, name: "\(prefix)-sheet-protected")
        if confirm.waitForExistence(timeout: 2) { waitUntilEnabled(confirm) }
        capture(app, name: "\(prefix)-sheet")
        try audit(app)
        scrollTo(confirm, in: app)
        waitUntilEnabled(confirm)
        try auditOnly(["confirm.approve"], in: app)
        /// The audit can scroll the sheet, so the button can be off the page now.
        scrollTo(confirm, in: app)
        confirm.tap()
        XCTAssertTrue(element(app, "flow.committed").waitForExistence(timeout: Self.timeout))
        capture(app, name: "\(prefix)-committed")
        try audit(app)
        app.terminate()

        app = launch(review: "claim", configuration)
        let decline = app.buttons["review.decision.decline"]
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        scrollTo(decline, in: app)
        XCTAssertTrue(decline.isHittable)
        try auditOnly(["review.decision.decline"], in: app)
        app.terminate()

        app = launch(review: "cancelStep2", configuration)
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        try approve(app)
        XCTAssertTrue(element(app, "flow.failure").waitForExistence(timeout: Self.timeout))
        capture(app, name: "\(prefix)-failure")
        try audit(app)
        app.terminate()

        app = launch(result: "resultAttention", configuration)
        XCTAssertTrue(element(app, "result.headline").waitForExistence(timeout: Self.timeout))
        capture(app, name: "\(prefix)-result")
        try audit(app)
        app.terminate()
    }

    /// Opens the sheet and does not scroll it. The audit of the sheet runs at
    /// its top. After a scroll, a terms row can stay partly below the bar of
    /// the sheet, and the audit then gives that row the frame of an earlier
    /// position, so the check cannot see the bar. At the largest text size,
    /// the approve button of the sheet is thus below the visible area during
    /// the audit; the other four audits see it. Each button of the decision bar
    /// gets its own audit after the scroll to it, because at the largest text
    /// size the review audit runs before the list shows the bar.
    @MainActor
    private func openTheSheetAtTheTop(_ app: XCUIApplication) throws {
        let approve = app.buttons["review.decision.approve"]
        scrollTo(approve, in: app)
        XCTAssertTrue(approve.isHittable)
        try auditOnly(["review.decision.approve"], in: app)
        scrollTo(approve, in: app)
        approve.tap()
        XCTAssertTrue(app.buttons["confirm.cancel"].waitForExistence(timeout: Self.timeout))
    }

    /// Audits only the buttons with `identifiers`, after the scroll to them.
    /// The audit at the top of a page does not see a button below the visible
    /// area at the largest text size. After the scroll, a terms row can be
    /// partly below the bar with a stale frame, so this audit ignores each
    /// issue of another element. Those elements had their audit at the top.
    /// First, each button moves out from below a bar, so that the contrast
    /// check measures it in clear view, and the test fails if it cannot.
    @MainActor
    private func auditOnly(_ identifiers: Set<String>, in app: XCUIApplication) throws {
        for identifier in identifiers.sorted() {
            let button = app.buttons[identifier]
            var attempts = 0
            while attempts < 3, let distance = distanceToClearView(of: button, in: app) {
                drag(app, by: distance)
                attempts += 1
            }
            XCTAssertNil(
                distanceToClearView(of: button, in: app),
                "\(identifier) is not in clear view: \(button.frame)"
            )
            XCTAssertTrue(waitUntilStill(button), "\(identifier) still moves")
        }
        try Self.audit(app, for: [.contrast, .dynamicType, .hitRegion, .textClipped]) { issue in
            guard identifiers.contains(issue.element?.identifier ?? "") else { return true }
            self.describe(issue)
            return false
        }
    }

    /// Moves the page content up by `distance` points (down for a negative distance), without
    /// momentum, so the audit after it measures a still page.
    @MainActor
    private func drag(_ app: XCUIApplication, by distance: CGFloat) {
        let start = app.windows.firstMatch.coordinate(
            withNormalizedOffset: CGVector(dx: 0.5, dy: distance > 0 ? 0.6 : 0.3)
        )
        start.press(
            forDuration: 0.1,
            thenDragTo: start.withOffset(CGVector(dx: 0, dy: -distance)),
            withVelocity: .slow,
            thenHoldForDuration: 0.5
        )
    }

    /// Waits until the frame of `element` is the same in two reads 0.5 s apart, at most 5 s.
    /// A swipe scrolls with momentum, and the contrast check measures a moving page wrong; a
    /// slow run, as under a sanitizer, makes the momentum last longer.
    @MainActor
    private func waitUntilStill(_ element: XCUIElement) -> Bool {
        var last = element.frame
        for _ in 0..<10 {
            _ = XCTWaiter.wait(for: [XCTestExpectation(description: "still")], timeout: 0.5)
            let now = element.frame
            if now == last { return true }
            last = now
        }
        return false
    }

    /// The distance that moves `element` into the clear area between the bars and inside the
    /// window, with a margin of 16 pt: positive to move the content up, negative to move it down.
    /// Nil if the element is in the clear area already.
    @MainActor
    private func distanceToClearView(of element: XCUIElement, in app: XCUIApplication)
        -> CGFloat?
    {
        let window = app.windows.firstMatch.frame
        let tabBar = app.tabBars.firstMatch
        let navigationBars = app.navigationBars.allElementsBoundByIndex.filter(\.exists)
        let bottom = tabBar.exists ? min(window.maxY, tabBar.frame.minY) : window.maxY
        let top = navigationBars.map(\.frame.maxY).max() ?? window.minY
        let frame = element.frame
        if frame.maxY > bottom { return frame.maxY - bottom + 16 }
        if frame.minY < top { return -(top - frame.minY + 16) }
        return nil
    }

    /// The texts with a measured Dynamic Type report. On the review and the sheet, the "Dynamic
    /// Type font sizes are partially unsupported" check reports these texts in every run. The
    /// report follows the position of a text, not its font: the check makes the text larger, and
    /// the content above pushes the lower texts down. On iOS 27.2, with "Before you decide" as
    /// the first section, the check did not report its deadline and freshness lines. It reported
    /// the question instead, which was then lower on the page. The texts use text styles, and the
    /// screens set no size limit. ``testTheTermsGrowWithTheTextSize()`` measures that each of
    /// them grows at an accessibility size. The check ignores only this report, and only for these
    /// identifiers; each other text gets the full check.
    static let measuredDynamicTypeReports: Set<String> = [
        "terms.title",
        "review.deadline",
        "review.freshness",
        "review.beforeYouDecide",
        "review.transferability.title",
        "review.transferability.text",
    ]

    /// The report of ``measuredDynamicTypeReports``. A text with a fixed font size gets another
    /// report, "Dynamic Type font sizes are unsupported", at each position, and that report stays
    /// a failure.
    static let partialDynamicType = "Dynamic Type font sizes are partially unsupported"

    /// Runs the full audit of the screen that shows now, except the measured Dynamic Type
    /// reports of ``measuredDynamicTypeReports``.
    @MainActor
    private func audit(_ app: XCUIApplication) throws {
        try auditInClearView(app) { issue in
            issue.auditType == .dynamicType
                && issue.compactDescription == Self.partialDynamicType
                && Self.measuredDynamicTypeReports.contains(issue.element?.identifier ?? "")
        }
    }
}
