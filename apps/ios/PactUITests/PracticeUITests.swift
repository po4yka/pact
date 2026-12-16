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
        try app.performAccessibilityAudit()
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
        try app.performAccessibilityAudit()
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
        let frame = feedback.frame.insetBy(dx: -1, dy: -1)
        try app.performAccessibilityAudit { issue in
            guard issue.auditType == .textClipped, let element = issue.element else {
                return false
            }
            let text = element.label
            return !text.isEmpty && label.contains(text) && frame.contains(element.frame)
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
