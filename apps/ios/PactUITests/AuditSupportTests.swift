// SPDX-License-Identifier: MPL-2.0

import XCTest

/// Negative tests of the audit helper. The probe screen has elements with a
/// real low contrast. The tests prove that each exclusion of the helper does
/// not hide an issue of an element that the user can see.
nonisolated final class AuditSupportTests: XCTestCase {
    private static let timeout: TimeInterval = 15

    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    private func launch(_ layout: String) -> XCUIApplication {
        XCUIDevice.shared.appearance = .light
        let app = XCUIApplication()
        app.launchArguments = ["-PactUITestFakeCore", "-PactUITestAuditProbe", layout]
        app.launch()
        openVaultIfNeeded(app)
        let requests = app.tabBars.buttons.element(boundBy: 1)
        XCTAssertTrue(requests.waitForExistence(timeout: Self.timeout))
        requests.tap()
        return app
    }

    /// Audits the contrast and gives the exclusion of each issue of a probe
    /// element, by identifier. "none" means that the issue fails the audit.
    @MainActor
    private func probeIssues(_ app: XCUIApplication) throws -> [String: String] {
        var found: [String: String] = [:]
        try app.performAccessibilityAudit(for: .contrast) { issue in
            if let identifier = issue.element?.identifier, identifier.hasPrefix("probe.") {
                found[identifier] = Self.exclusion(app, issue)?.rawValue ?? "none"
            }
            return true
        }
        return found
    }

    /// A pale button below the navigation bar has the label of a bar button,
    /// and a pale text is in clear view. The bar exclusions do not apply.
    @MainActor
    func testAPaleElementInClearViewFailsTheAudit() throws {
        let app = launch("list")
        XCTAssertTrue(app.staticTexts["probe.text"].waitForExistence(timeout: Self.timeout))
        let found = try probeIssues(app)
        XCTAssertEqual(found["probe.button"], "none")
        XCTAssertEqual(found["probe.text"], "none")
    }

    /// A pale text on a sheet fails the audit.
    @MainActor
    func testAPaleTextOnTheSheetInFrontFailsTheAudit() throws {
        let app = launch("list")
        let open = app.buttons["probe.open"]
        XCTAssertTrue(open.waitForExistence(timeout: Self.timeout))
        open.tap()
        XCTAssertTrue(app.staticTexts["probe.sheetText"].waitForExistence(timeout: Self.timeout))
        let found = try probeIssues(app)
        XCTAssertEqual(found["probe.sheetText"], "none")
    }

    /// A pale text that stays below the navigation bar after the scroll fails
    /// the second audit. A second text with the same label and a good contrast
    /// is first in the element tree and in clear view, so neither the label
    /// nor the first match of the label can clear the pale one.
    @MainActor
    func testAPaleTextThatStaysBelowABarFailsTheAudit() throws {
        let app = launch("pinned")
        let pinned = app.staticTexts["probe.pinned"]
        XCTAssertTrue(pinned.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.navigationBars.firstMatch.frame.intersects(pinned.frame))
        let failures = try auditFailures(app, for: .contrast)
        XCTAssertTrue(
            failures.contains { $0.hasPrefix("Contrast") && $0.hasSuffix("(Pinned pale text)") },
            "The second audit fails the covered label: \(failures)"
        )
    }

    /// The pinned button covers a pale text, and the move for this text brings a second pale text
    /// from below the screen behind the button. Each text fails the audit in clear view.
    @MainActor
    func testAPaleTextThatTheMoveBringsBehindAPinnedButtonFailsTheAudit() throws {
        let app = launch("pinnedButton")
        let button = app.buttons["inbox.endSession"]
        XCTAssertTrue(button.waitForExistence(timeout: Self.timeout))
        let first = app.staticTexts["Pale text behind the button"]
        XCTAssertTrue(Self.fadedArea(of: button).intersects(first.frame))
        let second = app.staticTexts["Pale text below the screen"]
        XCTAssertGreaterThan(second.frame.minY, button.frame.maxY)
        let failures = try auditFailures(app, for: .contrast)
        for text in [first, second] {
            XCTAssertTrue(
                failures.contains { $0.hasPrefix("Contrast") && $0.hasSuffix("(\(text.label))") },
                "The audit fails \(text.label): \(failures)"
            )
        }
        XCTAssertFalse(failures.contains { $0.contains("no audit in clear view") }, "\(failures)")
    }

    /// The band of the scroll edge effect below the navigation bar is 16 pt high. A pale text
    /// that starts 15 pt below the bar is in the band, and the exclusion applies. A pale text
    /// that starts 17 pt below the bar is not in the band, and it fails the audit.
    @MainActor
    func testTheBandBelowTheBarExcludesOnlyAnElementInIt() throws {
        let app = launch("band")
        let inBand = app.staticTexts["probe.inBand"]
        let belowBand = app.staticTexts["probe.belowBand"]
        XCTAssertTrue(inBand.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(belowBand.waitForExistence(timeout: Self.timeout))
        let edge = app.navigationBars.firstMatch.frame.maxY
        XCTAssertEqual(inBand.frame.minY - edge, 15, accuracy: 0.5)
        XCTAssertEqual(belowBand.frame.minY - edge, 17, accuracy: 0.5)
        let found = try probeIssues(app)
        XCTAssertEqual(found["probe.inBand"], AuditExclusion.belowBar.rawValue)
        XCTAssertEqual(found["probe.belowBand"], "none")
        let clear = try Self.labelsInClearView(app)
        XCTAssertFalse(clear.contains("Pale text in the band"))
        XCTAssertTrue(clear.contains("Pale text below the band"))
    }

    /// The full helper, not only its exclusion rule, fails on the pale
    /// elements of the list probe.
    @MainActor
    func testTheHelperFailsOnThePaleListProbe() throws {
        let app = launch("list")
        XCTAssertTrue(app.staticTexts["probe.text"].waitForExistence(timeout: Self.timeout))
        let failures = try auditFailures(app, for: .contrast)
        XCTAssertTrue(failures.contains { $0.contains("Pale text") }, "\(failures)")
        XCTAssertTrue(failures.contains { $0.contains("Probe") }, "\(failures)")
    }

    /// The first frame is the "Recipient" label of the Russian review screen on an iPhone Pro
    /// Max, after the scroll to the approve button. The contrast check did not return from it.
    func testAFrameJustOutsideTheScreenLeavesASliver() {
        let screen = CGRect(x: 0, y: 0, width: 440, height: 956)
        let sliver = { (y: CGFloat) in
            Self.leavesSliver(CGRect(x: 40, y: y, width: 93, height: 20.333), on: screen)
        }
        XCTAssertTrue(sliver(-22.667))
        XCTAssertTrue(sliver(957.5))
        XCTAssertFalse(sliver(-30))
        XCTAssertFalse(sliver(-10))
        XCTAssertFalse(sliver(400))
        XCTAssertFalse(sliver(960))
    }

    /// A button below the navigation bar has the label of a bar button and a
    /// fixed font size. The bar-button exclusion does not hide its Dynamic
    /// Type issue. The report is not `partialDynamicType`, so the measured
    /// exclusions of the other tests do not hide a fixed font.
    @MainActor
    func testAFixedSizeButtonBelowTheBarFailsTheDynamicTypeAudit() throws {
        let app = launch("list")
        XCTAssertTrue(app.buttons["probe.button"].waitForExistence(timeout: Self.timeout))
        var found: String?
        var report: String?
        try app.performAccessibilityAudit(for: .dynamicType) { issue in
            if issue.element?.identifier == "probe.button" {
                report = issue.compactDescription
                found = Self.exclusion(app, issue)?.rawValue ?? "none"
            }
            return true
        }
        XCTAssertEqual(found, "none")
        XCTAssertEqual(report, "Dynamic Type font sizes are unsupported")
    }
}
