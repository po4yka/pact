// SPDX-License-Identifier: MPL-2.0

import XCTest

nonisolated final class PracticeUITests: XCTestCase {
    @MainActor
    func testRussianExercisesAndProfileLabels() throws {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU"]
        app.launch()
        let tabs = app.tabBars.buttons
        XCTAssertTrue(tabs["Хранилище"].waitForExistence(timeout: 15))
        tabs["Запросы"].tap()
        XCTAssertTrue(app.buttons["Запрос отклонён"].waitForExistence(timeout: 10))
        capture(app, name: "requests")
        try audit(app)
        app.buttons["Запрос подтверждён"].tap()
        let explanation = app.staticTexts.matching(
            NSPredicate(format: "label BEGINSWITH %@", "Посмотрите пояснение")
        ).firstMatch
        XCTAssertTrue(explanation.waitForExistence(timeout: 5))
        XCTAssertTrue(explanation.label.contains("Ваш ответ: Запрос подтверждён"))
        XCTAssertTrue(explanation.label.contains("Правильный ответ: Запрос отклонён"))
        capture(app, name: "explanation")
        try audit(app, feedback: explanation)
        app.buttons["Следующий пример"].tap()
        app.buttons["Срок истёк"].tap()
        XCTAssertTrue(
            app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Верно")).firstMatch
                .waitForExistence(timeout: 5)
        )
        tabs["Контакты"].tap()
        let equal = app.buttons["Все строки совпадают"]
        XCTAssertTrue(equal.waitForExistence(timeout: 5))
        capture(app, name: "contacts")
        try audit(app)
        equal.tap()
        XCTAssertTrue(app.buttons["Новые коды"].waitForExistence(timeout: 5))
        let comparison = app.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "Ваш ответ: Все строки совпадают")
        ).firstMatch
        XCTAssertTrue(comparison.exists)
        capture(app, name: "comparison")
        try audit(app, feedback: comparison)
        app.buttons["Новые коды"].tap()
        XCTAssertTrue(equal.waitForExistence(timeout: 5))
        tabs["О Pact"].tap()
        XCTAssertTrue(app.staticTexts["Криптографические профили"].waitForExistence(timeout: 10))
        capture(app, name: "profiles")
    }

    /// Runs the full audit. The text-clipped check measures a wrapped text at its own frame width,
    /// so it can report a text in the feedback that the screen shows in full. The feedback element
    /// combines these texts, and the test reads its full label. The check ignores a text only if
    /// its label is part of that label and its frame is inside the feedback element.
    @MainActor
    private func audit(_ app: XCUIApplication, feedback: XCUIElement) throws {
        let label = feedback.label
        try audit(app) { issue in
            guard issue.auditType == .textClipped, let element = issue.element else {
                return false
            }
            let text = element.label
            let frame = feedback.frame.insetBy(dx: -1, dy: -1)
            return !text.isEmpty && label.contains(text) && frame.contains(element.frame)
        }
    }

    /// Runs the full audit at two scroll positions. The tab bar and the navigation bar are Liquid
    /// Glass with a scroll edge effect: they blur and fade the content below them. The contrast of
    /// a text that is partly below a bar thus depends on the scroll position of the page, and the
    /// exercises are random, so this position changes from run to run. The check ignores a
    /// contrast issue only for an element whose frame intersects a bar. Then the test scrolls the
    /// page and audits it again, so that each such element gets an audit in clear view. An element
    /// that is below a bar at both positions fails the test.
    @MainActor
    private func audit(
        _ app: XCUIApplication,
        ignoring ignored: @escaping (XCUIAccessibilityAuditIssue) -> Bool = { _ in false }
    ) throws {
        var covered: [String] = []
        var towardTop = false
        try app.performAccessibilityAudit { issue in
            if ignored(issue) { return true }
            guard let bar = Self.coveringBar(app, issue), let element = issue.element else {
                return false
            }
            covered.append(element.label)
            towardTop = towardTop || bar.elementType == .tabBar
            return true
        }
        guard !covered.isEmpty else { return }
        Self.drag(app, up: towardTop)
        let window = app.windows.firstMatch.frame
        let bars = [app.tabBars.firstMatch, app.navigationBars.firstMatch].filter(\.exists)
        for label in covered {
            let frame = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label == %@", label)).firstMatch.frame
            XCTAssertTrue(
                window.contains(frame) && !bars.contains { $0.frame.intersects(frame) },
                "\(label) is not in clear view after the scroll"
            )
        }
        try app.performAccessibilityAudit { issue in
            if ignored(issue) { return true }
            guard Self.coveringBar(app, issue) != nil, let element = issue.element else {
                return false
            }
            return !covered.contains(element.label)
        }
        Self.drag(app, up: !towardTop)
    }

    /// Scrolls the page by 200 pt without momentum. The audit after it needs a still page: during
    /// a scroll, the contrast check measures blurred text.
    @MainActor
    private static func drag(_ app: XCUIApplication, up: Bool) {
        let start = app.windows.firstMatch.coordinate(
            withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)
        )
        let end = start.withOffset(CGVector(dx: 0, dy: up ? -200 : 200))
        start.press(
            forDuration: 0.1,
            thenDragTo: end,
            withVelocity: .slow,
            thenHoldForDuration: 0.5
        )
    }

    /// The tab bar or the navigation bar that intersects the element of a contrast issue.
    @MainActor
    private static func coveringBar(_ app: XCUIApplication, _ issue: XCUIAccessibilityAuditIssue)
        -> XCUIElement?
    {
        guard issue.auditType == .contrast, let frame = issue.element?.frame else { return nil }
        return [app.tabBars.firstMatch, app.navigationBars.firstMatch].first { bar in
            bar.exists && bar.frame.intersects(frame)
        }
    }

    @MainActor
    private func capture(_ app: XCUIApplication, name: String) {
        let image = XCTAttachment(screenshot: app.screenshot())
        image.name = name
        image.lifetime = .keepAlways
        add(image)
    }
}
