// SPDX-License-Identifier: MPL-2.0

import XCTest

/// One way to show the screens: the language, the text size, the appearance.
nonisolated struct FlowConfiguration: Sendable {
    let name: String
    var russian = false
    var largeText = false
    var dark = false

    var arguments: [String] {
        var result: [String] = []
        if dark { result.append("-PactUITestDark") }
        if russian { result += ["-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU"] }
        if largeText {
            result += [
                "-UIPreferredContentSizeCategoryName",
                "UICTContentSizeCategoryAccessibilityXXL",
            ]
        }
        return result
    }
}

/// The shared helpers of the request flow tests: the launch with the fake core and its fixtures,
/// the approval steps, and the queries of the screen.
protocol RequestFlowTesting: XCTestCase {}

extension RequestFlowTesting {
    /// The text of `UITestFakeCore.launchArgument` in the application target.
    static var fakeCoreArgument: String { "-PactUITestFakeCore" }
    /// The time that the application can use to show a screen.
    static var timeout: TimeInterval { 10 }

    typealias Configuration = FlowConfiguration

    @MainActor
    func launch(
        review: String? = nil,
        result: String? = nil,
        _ configuration: Configuration = Configuration(name: "en"),
        extra: [String] = []
    ) -> XCUIApplication {
        XCUIDevice.shared.appearance = configuration.dark ? .dark : .light
        let app = XCUIApplication()
        var arguments = [Self.fakeCoreArgument, "-PactUITestVault", "resume"]
        arguments += configuration.arguments
        if let review { arguments += ["-PactUITestReview", review] }
        if let result { arguments += ["-PactUITestResult", result] }
        arguments += extra
        app.launchArguments = arguments
        app.launch()
        let requests = app.tabBars.buttons.element(boundBy: 1)
        XCTAssertTrue(requests.waitForExistence(timeout: Self.timeout))
        requests.tap()
        return app
    }

    /// Taps the approve button of the review, then the one of the sheet after
    /// its input protection.
    @MainActor
    func approve(_ app: XCUIApplication) throws {
        try approveOpeningTheSheet(app)
        let confirm = app.buttons["confirm.approve"]
        waitUntilEnabled(confirm)
        scrollTo(confirm, in: app)
        confirm.tap()
    }

    @MainActor
    func approveOpeningTheSheet(_ app: XCUIApplication) throws {
        let approve = app.buttons["review.decision.approve"]
        scrollTo(approve, in: app)
        approve.tap()
        XCTAssertTrue(app.buttons["confirm.cancel"].waitForExistence(timeout: Self.timeout))
        let confirm = app.buttons["confirm.approve"]
        if !confirm.waitForExistence(timeout: 2) { scrollTo(confirm, in: app) }
        XCTAssertTrue(confirm.waitForExistence(timeout: Self.timeout))
    }

    /// Waits at most `timeout` until the button accepts input.
    @MainActor
    func waitUntilEnabled(
        _ button: XCUIElement,
        timeout: TimeInterval = 3,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        XCTAssertTrue(
            button.wait(for: \.isEnabled, toEqual: true, timeout: timeout),
            "The approval button did not become enabled",
            file: file,
            line: line
        )
    }

    /// The first pairing needs a name for this phone.
    @MainActor
    func typeDeviceName(_ app: XCUIApplication) {
        let field = app.textFields["deviceName.field"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        scrollTo(field, in: app)
        field.tap()
        field.typeText("Anna\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 10))
    }

    /// Scrolls up to twelve times down the page, then up to twelve times back,
    /// until `element` is on the screen. A large text size moves the buttons far
    /// below the visible area, and an audit can scroll the page.
    @MainActor
    func scrollTo(_ element: XCUIElement, in app: XCUIApplication) {
        var attempts = 0
        while !element.isHittable && attempts < 12 {
            app.swipeUp()
            attempts += 1
        }
        attempts = 0
        while !element.isHittable && attempts < 12 {
            app.swipeDown()
            attempts += 1
        }
    }

    @MainActor
    func element(_ app: XCUIApplication, _ identifier: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    @MainActor
    func text(_ app: XCUIApplication, _ fragment: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", fragment)).firstMatch
    }
}
