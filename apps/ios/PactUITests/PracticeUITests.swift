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
        XCTAssertTrue(
            app.staticTexts.matching(
                NSPredicate(format: "label BEGINSWITH %@", "Посмотрите пояснение")
            ).firstMatch.waitForExistence(timeout: 5)
        )
        capture(app, name: "explanation")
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
        capture(app, name: "comparison")
        app.buttons["Новые коды"].tap()
        XCTAssertTrue(equal.waitForExistence(timeout: 5))
        tabs["О Pact"].tap()
        XCTAssertTrue(app.staticTexts["Криптографические профили"].waitForExistence(timeout: 10))
        capture(app, name: "profiles")
    }

    @MainActor
    private func capture(_ app: XCUIApplication, name: String) {
        let image = XCTAttachment(screenshot: app.screenshot())
        image.name = name
        image.lifetime = .keepAlways
        add(image)
    }
}
