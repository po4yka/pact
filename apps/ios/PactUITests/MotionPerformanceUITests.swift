// SPDX-License-Identifier: MPL-2.0

import LocalAuthentication
import XCTest

/// The hitch measurements of the stage 2 motion (docs/PERFORMANCE.md).
///
/// Each test measures one journey with `XCTHitchMetric`. The profile test also
/// uses the system navigation signposts (`XCTOSSignpostMetric`). The optional
/// device benchmark targets zero hitches. Use the simulator to check the
/// journeys. Its timing does not represent device performance.
///
/// The tests are not in the `Pact` test plan, so `test.sh` and CI do not run
/// them. Run them with the `PactPerformance` test plan (`performance.sh`). The
/// tests use the normal application, not the fake core, so that they also run
/// with the Release configuration. The device language must be English.
///
/// `XCTestCase` has nonisolated initializers, so the class is `nonisolated`,
/// and each method that uses XCUITest runs on the main actor.
nonisolated final class MotionPerformanceUITests: XCTestCase {
    /// The time that the application can use to show a screen.
    private static let timeout: TimeInterval = 15
    /// The time after the last input for a spring to come to rest. The
    /// slowest token, `slowSpatial`, settles in less than 0.5 s.
    private static let settle: TimeInterval = 0.7
    /// The count of measured iterations. XCTest also runs one iteration
    /// before them that it does not record.
    private static let iterations = 5

    override func setUp() {
        continueAfterFailure = false
    }

    /// F11: the About seal follows a fast drag, and the release spring uses
    /// the drag velocity.
    @MainActor
    func testAboutDiscDragAndRelease() {
        let app = launchToTab("About")
        let disc = app.buttons["Split Pact seal"]
        XCTAssertTrue(disc.waitForExistence(timeout: Self.timeout))
        measure(metrics: [XCTHitchMetric(application: app)], options: Self.options()) {
            fling(disc, to: 0.95)
            fling(disc, to: 0.05)
            disc.tap()
            Self.waitForRest()
            disc.tap()
            Self.waitForRest()
        }
    }

    /// The vault entry: "Go to vault" closes the Welcome lesson, and the
    /// entry seal plays its entrance on the screen that creates the vault.
    /// The lesson shows only when there is no vault, and the seal shows only
    /// when the device has a passcode. The seal plays the entrance once in
    /// each process, so each iteration launches the application again. On a
    /// simulator the vault is not available, so the test skips.
    @MainActor
    func testVaultEntry() throws {
        try XCTSkipIf(
            ProcessInfo.processInfo.environment["SIMULATOR_UDID"] != nil,
            "A simulator has no vault, so the Welcome lesson does not show."
        )
        let context = LAContext()
        let passcode = unsafe context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
        XCTAssertTrue(passcode, "No passcode. Without it, the vault screen shows no seal.")
        let app = XCUIApplication()
        let options = Self.options()
        options.invocationOptions = [.manuallyStart, .manuallyStop]
        measure(metrics: [XCTHitchMetric(application: app)], options: options) {
            app.launch()
            let skip = app.buttons["Go to vault"]
            guard skip.waitForExistence(timeout: Self.timeout) else {
                XCTFail("No Welcome lesson. Remove the vault (docs/PERFORMANCE.md).")
                return
            }
            for _ in 0..<6 where !skip.isHittable { app.swipeUp() }
            Self.waitForRest()
            startMeasuring()
            skip.tap()
            XCTAssertTrue(app.buttons["Create vault"].waitForExistence(timeout: Self.timeout))
            Self.waitForRest()
            stopMeasuring()
        }
    }

    /// F14 and F12: a profile row opens the profile with the zoom transition,
    /// and the edge swipe closes it with the interactive zoom transition.
    @MainActor
    func testProfileZoomAndBackSwipe() {
        let app = launchToTab("About")
        let row = app.buttons.matching(
            NSPredicate(format: "label CONTAINS %@", "Digital signatures")
        ).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
        let about = app.navigationBars["About Pact"]
        let metrics: [any XCTMetric] = [
            XCTHitchMetric(application: app),
            XCTOSSignpostMetric.navigationTransitionMetric,
            XCTOSSignpostMetric.customNavigationTransitionMetric,
        ]
        measure(metrics: metrics, options: Self.options()) {
            row.tap()
            XCTAssertTrue(about.waitForNonExistence(timeout: Self.timeout))
            Self.waitForRest()
            Self.backSwipe(in: app)
            XCTAssertTrue(about.waitForExistence(timeout: Self.timeout))
            Self.waitForRest()
        }
    }

    /// F12: each tab of the tab bar.
    @MainActor
    func testTabSwitches() {
        let app = launchToTab("Vault")
        let tabs = ["Requests", "Contacts", "Settings", "Vault"].map { app.tabBars.buttons[$0] }
        measure(metrics: [XCTHitchMetric(application: app)], options: Self.options()) {
            for tab in tabs {
                tab.tap()
                Self.waitForRest()
            }
        }
    }

    @MainActor
    func testCodeComparison() {
        let app = launchToTab("Contacts")
        let options = Self.options()
        options.iterationCount = 10
        let compare = app.buttons["All rows match"]
        XCTAssertTrue(compare.waitForExistence(timeout: Self.timeout))
        measure(metrics: [XCTHitchMetric(application: app)], options: options) {
            compare.tap()
            Self.waitForRest()
            app.buttons["New codes"].tap()
            XCTAssertTrue(compare.waitForExistence(timeout: Self.timeout))
            Self.waitForRest()
        }
    }

    @MainActor
    func testReplyPractice() {
        let app = launchToTab("Requests")
        let options = Self.options()
        options.iterationCount = 10
        let answer = app.buttons["Request declined"]
        XCTAssertTrue(answer.waitForExistence(timeout: Self.timeout))
        measure(metrics: [XCTHitchMetric(application: app)], options: options) {
            for index in 1...5 {
                answer.tap()
                Self.waitForRest()
                app.buttons[index == 5 ? "Start again" : "Next example"].tap()
                XCTAssertTrue(answer.waitForExistence(timeout: Self.timeout))
                Self.waitForRest()
            }
        }
    }

    /// Launches the application, closes the Welcome lesson if it shows, and
    /// selects the tab with the title `title`.
    @MainActor
    private func launchToTab(_ title: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launch()
        openVaultIfNeeded(app)
        let tab = app.tabBars.buttons[title == "About" ? "Settings" : title]
        XCTAssertTrue(tab.waitForExistence(timeout: Self.timeout))
        tab.tap()
        if title == "About" { app.buttons["About Pact"].tap() }
        Self.waitForRest()
        return app
    }

    /// Drags `element` fast from its center to the horizontal position `x` (0
    /// is the leading edge, 1 the trailing edge) and releases it.
    @MainActor
    private func fling(_ element: XCUIElement, to x: CGFloat) {
        let start = element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let end = element.coordinate(withNormalizedOffset: CGVector(dx: x, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .fast, thenHoldForDuration: 0)
        Self.waitForRest()
    }

    /// A slow swipe from the leading edge: the interactive back transition
    /// follows the finger before it completes.
    @MainActor
    private static func backSwipe(in app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.01, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0)
    }

    private static func waitForRest() {
        Thread.sleep(forTimeInterval: settle)
    }

    private static func options() -> XCTMeasureOptions {
        let options = XCTMeasureOptions()
        options.iterationCount = iterations
        return options
    }
}
