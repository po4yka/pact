// SPDX-License-Identifier: MPL-2.0

import XCTest

nonisolated final class PracticeUITests: XCTestCase {
    @MainActor
    private func guide(_ entry: String, extra: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-PactUITestFakeCore", "-PactUITestVault", entry] + extra
        app.launch()
        return app
    }

    @MainActor
    func testGuideOpensFromSetupAndErrorButNotFromUnlock() {
        for entry in ["resume", "failure"] {
            let app = guide(entry)
            let help = app.buttons["How Pact works"]
            XCTAssertTrue(help.waitForExistence(timeout: 15))
            XCTAssertFalse(app.buttons["See an example"].exists)
            if entry == "failure" {
                XCTAssertTrue(app.staticTexts["Vault unavailable"].exists)
            }
            help.tap()
            XCTAssertTrue(app.buttons["See an example"].waitForExistence(timeout: 2))
            XCTAssertTrue(app.buttons["Go to vault"].isHittable)
            app.terminate()
        }
        let app = guide("unlock")
        let actions = app.buttons.matching(
            NSPredicate(format: "label IN %@", ["Unlock vault", "Check again"])
        )
        XCTAssertTrue(actions.firstMatch.waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["How Pact works"].exists)
        XCTAssertFalse(app.buttons["See an example"].exists)
    }

    @MainActor
    func testLargeTextReturnsToTheStartOfEachScene() {
        let sizes = FlowConfiguration(name: "ru-large", russian: true, largeText: true)
        let app = guide("create", extra: sizes.arguments)
        let start = app.buttons["Разобрать пример"]
        XCTAssertTrue(start.waitForExistence(timeout: 15))
        for _ in 0..<3 where !start.isHittable { app.swipeUp() }
        start.tap()
        let pause = app.buttons["Пауза"]
        XCTAssertTrue(pause.waitForExistence(timeout: 5))
        for _ in 0..<3 where !pause.isHittable { app.swipeUp() }
        pause.tap()
        let play = app.buttons["Продолжить"]
        XCTAssertTrue(play.waitForExistence(timeout: 3))
        XCTAssertTrue(app.frame.contains(play.frame))
        for name in ["Следующая сцена", "Назад"] {
            let arrow = app.buttons[name]
            for _ in 0..<3 where !arrow.isHittable { app.swipeUp() }
            arrow.tap()
            let skip = app.buttons["К хранилищу"]
            XCTAssertTrue(skip.wait(for: \.isHittable, toEqual: true, timeout: 5))
            XCTAssertTrue(app.frame.contains(skip.frame))
        }
    }

    @MainActor
    func testWelcomeLeadsToPracticeAndDoesNotReopenOnReturn() throws {
        continueAfterFailure = false
        let app = guide("create")
        let start = app.buttons["See an example"]
        XCTAssertTrue(start.waitForExistence(timeout: 15))
        for tab in AppTab.allCases { XCTAssertFalse(app.tab(tab).exists) }
        capture(app, name: "welcome")
        try Self.audit(app, for: .all) { _ in false }
        start.tap()
        let pause = app.buttons["Pause"]
        if pause.wait(for: \.isHittable, toEqual: true, timeout: 5) {
            pause.tap()
            XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 3))
        } else {
            XCTAssertTrue(app.staticTexts["Example · 1 of 5"].exists)
        }
        try checkScenes(app)
        let practice = app.buttons["Try sample codes"]
        XCTAssertTrue(practice.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Read a sample reply"].exists)
        capture(app, name: "practice")
        try Self.audit(app, for: .all) { _ in false }
        practice.tap()
        XCTAssertTrue(app.buttons["All rows match"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.tab(.contacts).isSelected)
        app.buttons["practice.finish"].tap()
        XCTAssertTrue(app.navigationBars["Vault"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["How Pact works"].waitForExistence(timeout: 5))
        XCTAssertFalse(start.exists)
    }

    @MainActor
    private func checkScenes(_ app: XCUIApplication) throws {
        let scenes = [
            ("call", "Familiar voice."), ("pair", "It starts"), ("request", "One request."),
            ("reply", "Signed reply."), ("expiry", "What if the reply"),
        ]
        func heading(_ text: String) -> XCUIElement {
            app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", text)).firstMatch
        }
        let back = app.buttons["Back"]
        let forward = app.buttons["Next scene"]
        XCTAssertTrue(forward.waitForExistence(timeout: 5))
        let first = heading(scenes[0].1)
        for _ in scenes.dropFirst() {
            if first.exists { break }
            back.tap()
        }
        XCTAssertTrue(first.waitForExistence(timeout: 5))
        forward.tap()
        XCTAssertTrue(heading(scenes[1].1).waitForExistence(timeout: 5))
        back.tap()
        for (name, title) in scenes {
            XCTAssertTrue(heading(title).waitForExistence(timeout: 5), name)
            capture(app, name: name)
            try Self.audit(app, for: .all) { _ in false }
            forward.tap()
        }
    }

    @MainActor
    func testCodeRowsKeepTheirSpacingAndReadingAfterAChoice() {
        continueAfterFailure = false
        let app = guide("resume")
        let contacts = app.tab(.contacts)
        XCTAssertTrue(contacts.waitForExistence(timeout: 15))
        contacts.tap()
        let rows = (1...4).map { "Row \($0)" }
        let buttons = rows.map { app.buttons[$0] }
        XCTAssertTrue(buttons[0].waitForExistence(timeout: 5))
        let frames = buttons.map { $0.frame }
        let readings = buttons.map { $0.value as? String ?? "" }
        XCTAssertTrue(readings.allSatisfy { !$0.isEmpty })
        buttons[1].tap()
        XCTAssertTrue(buttons[1].isSelected)
        XCTAssertFalse(app.buttons["New codes"].exists)
        capture(app, name: "marked")
        app.buttons["The codes are different"].tap()
        let choice = app.sheets.buttons.matching(identifier: "practice.difference.2").firstMatch
        XCTAssertTrue(choice.waitForExistence(timeout: 5))
        choice.tap()
        XCTAssertTrue(app.buttons["New codes"].waitForExistence(timeout: 5))
        var origin: CGFloat = 0
        for (index, label) in rows.enumerated() {
            XCTAssertFalse(app.buttons[label].exists)
            let row = app.staticTexts[label + ", " + readings[index]]
            XCTAssertTrue(row.exists, app.debugDescription)
            if index == 0 { origin = row.frame.minY }
            XCTAssertEqual(row.frame.minX, frames[index].minX, accuracy: 0.5)
            XCTAssertEqual(
                row.frame.minY - origin,
                frames[index].minY - frames[0].minY,
                accuracy: 0.5
            )
        }
        app.buttons["New codes"].tap()
        XCTAssertTrue(buttons[0].waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["New codes"].exists)
    }

    @MainActor
    func testGuideOpensSampleRepliesEvenWhenTheTrialIsAvailable() {
        continueAfterFailure = false
        let app = guide("create", extra: ["-PactUITestTrial", "noPasscode"])
        let start = app.buttons["See an example"]
        XCTAssertTrue(start.waitForExistence(timeout: 15))
        start.tap()
        let next = app.buttons["Next scene"]
        XCTAssertTrue(next.waitForExistence(timeout: 5))
        for _ in 0..<5 where next.exists { next.tap() }
        let sample = app.buttons["Read a sample reply"]
        XCTAssertTrue(sample.waitForExistence(timeout: 5))
        sample.tap()
        XCTAssertTrue(app.buttons["Request declined"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.tab(.requests).isSelected)
        app.buttons["practice.finish"].tap()
        XCTAssertTrue(app.navigationBars["Vault"].waitForExistence(timeout: 5))
        app.tab(.settings).tap()
        app.buttons["Read a sample reply"].tap()
        app.buttons["Request declined"].tap()
        app.buttons["Open requests"].tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["requests.passcode"].waitForExistence(timeout: 5)
        )
    }

    @MainActor
    func testRecoveryGuideOpensContactsWithoutBypassingTheScreenLock() {
        continueAfterFailure = false
        let app = guide("unlock", extra: ["-PactUITestTrial", "noPasscode"])
        let settings = app.tab(.settings)
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        let guide = app.descendants(matching: .any)["phone.loss"].firstMatch
        XCTAssertTrue(guide.waitForExistence(timeout: 5))
        guide.tap()
        XCTAssertTrue(app.staticTexts["Prepare in advance"].waitForExistence(timeout: 5))
        capture(app, name: "settings-trial")
        let contacts = app.buttons["Open Contacts"]
        if !contacts.isHittable { app.swipeUp() }
        XCTAssertTrue(contacts.isHittable)
        capture(app, name: "settings-recovery")
        contacts.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["requests.passcode"].waitForExistence(timeout: 5)
        )
        XCTAssertTrue(app.tab(.contacts).isSelected)
    }

    /// The currency moves below a long amount. The input must continue in the same field.
    @MainActor
    func testPaymentPreviewCannotSend() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = [
            "-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-PactUITestPractice",
        ]
        app.launch()
        openVaultIfNeeded(app)
        let requests = app.tab(.requests)
        XCTAssertTrue(requests.waitForExistence(timeout: 10))
        requests.tap()
        let preview = app.buttons["requests.preview"]
        XCTAssertTrue(preview.waitForExistence(timeout: 8))
        preview.tap()
        let review = app.buttons["Review request"]
        XCTAssertTrue(app.textFields["Amount"].waitForExistence(timeout: 8))
        for _ in 0..<4 where !review.isHittable { app.swipeUp() }
        XCTAssertTrue(review.wait(for: \.isHittable, toEqual: true, timeout: 8))
        capture(app, name: "payment-form")
        review.tap()
        let error = app.staticTexts["payment.error.currency"]
        XCTAssertTrue(error.waitForExistence(timeout: 8))
        XCTAssertEqual(
            error.label,
            "Enter a supported three-letter currency code in uppercase, such as GEL."
        )
        app.typeText("GEL")
        XCTAssertEqual(app.textFields["Currency code"].value as? String, "GEL")
        XCTAssertFalse(error.exists)
        let amount = app.textFields["Amount"]
        let currency = app.textFields["Currency code"]
        amount.tap()
        XCTAssertLessThan(currency.frame.minY, amount.frame.maxY)
        app.typeText("184467440737095516.15")
        XCTAssertEqual(amount.value as? String, "184467440737095516.15")
        XCTAssertGreaterThanOrEqual(currency.frame.minY, amount.frame.maxY)
        capture(app, name: "payment-long-amount")
        XCTAssertFalse(app.buttons["Sign the request"].exists)
        let cancel = app.buttons["Cancel"]
        XCTAssertTrue(cancel.wait(for: \.isHittable, toEqual: true, timeout: 8))
        cancel.tap()
        XCTAssertTrue(preview.waitForExistence(timeout: 8))
    }

    @MainActor
    func testRussianExercisesAndProfileLabels() throws {
        let app = XCUIApplication()
        app.launchArguments = [
            "-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU", "-PactUITestPractice",
            "-PactUITestPracticeDifference", "4",
        ]
        app.launch()
        openVaultIfNeeded(app)
        XCTAssertTrue(app.tab(.vault).waitForExistence(timeout: 15))
        app.tab(.requests).tap()
        XCTAssertTrue(app.buttons["Запрос отклонён"].waitForExistence(timeout: 10))
        capture(app, name: "requests")
        try auditInClearView(app)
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
        app.tab(.contacts).tap()
        let equal = app.buttons["Все строки совпадают"]
        XCTAssertTrue(equal.waitForExistence(timeout: 5))
        capture(app, name: "contacts")
        try auditInClearView(app)
        equal.tap()
        XCTAssertTrue(app.buttons["Новые коды"].waitForExistence(timeout: 5))
        let comparison = app.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "Ваш ответ: Все строки совпадают")
        ).firstMatch
        XCTAssertTrue(comparison.exists)
        XCTAssertTrue(app.buttons["Разобрать пример ответа"].exists)
        capture(app, name: "comparison")
        try audit(app, feedback: comparison)
        app.buttons["Новые коды"].tap()
        XCTAssertTrue(equal.waitForExistence(timeout: 5))
        app.tab(.settings).tap()
        checkLocalGuide(app)
        app.buttons["О Pact"].tap()
        XCTAssertTrue(app.staticTexts["Криптографические профили"].waitForExistence(timeout: 10))
        capture(app, name: "profiles")
    }

}

extension PracticeUITests {
    @MainActor
    func testFirstPairIsVisibleAtMaximumTextSize() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = [
            "-AppleLanguages", "(ru)", "-AppleLocale", "ru_RU", "-PactUITestPractice",
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
        ]
        app.launch()
        openVaultIfNeeded(app)
        let codes = app.tab(.contacts)
        XCTAssertTrue(codes.waitForExistence(timeout: 15))
        codes.tap()
        let first = app.buttons["Строка 1"]
        XCTAssertTrue(first.wait(for: \.isHittable, toEqual: true, timeout: 5))
        XCTAssertTrue(app.frame.contains(first.frame))
        XCTAssertTrue(app.staticTexts["Сверьте пары. Сопряжение не выполняется."].exists)
        capture(app, name: "codes-ax5")
    }

    @MainActor
    func testClosingAnExerciseReturnsToSettings() {
        continueAfterFailure = false
        let app = guide("unlock")
        let settings = app.tab(.settings)
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        for action in ["Compare sample codes", "Read a sample reply"] {
            let start = app.buttons[action]
            XCTAssertTrue(start.waitForExistence(timeout: 5))
            start.tap()
            let close = app.buttons["practice.finish"]
            XCTAssertTrue(close.waitForExistence(timeout: 5))
            close.tap()
            XCTAssertTrue(start.waitForExistence(timeout: 5))
            XCTAssertTrue(settings.isSelected)
        }
    }

    @MainActor
    func testSettingsCanReplayAndDismissTheExampleWithoutOpeningTheVault() {
        continueAfterFailure = false
        let app = guide("unlock")
        let settings = app.tab(.settings)
        XCTAssertTrue(settings.waitForExistence(timeout: 15))
        settings.tap()
        let replay = app.buttons["settings.welcome"]
        XCTAssertTrue(replay.waitForExistence(timeout: 5))
        replay.tap()
        let close = app.buttons["Close"]
        XCTAssertTrue(close.wait(for: \.isHittable, toEqual: true, timeout: 5), "first open")
        if holdFirstScene(app) {
            app.buttons["Next scene"].tap()
            XCTAssertTrue(app.buttons["Play"].waitForExistence(timeout: 3), "paused scene")
        }
        capture(app, name: "story-from-settings")
        close.tap()
        XCTAssertTrue(replay.wait(for: \.isHittable, toEqual: true, timeout: 5), "after Close")
        XCTAssertTrue(settings.isSelected)
        replay.tap()
        XCTAssertTrue(close.wait(for: \.isHittable, toEqual: true, timeout: 5), "second open")
        holdFirstScene(app)
        app.buttons["Back"].tap()
        XCTAssertTrue(replay.wait(for: \.isHittable, toEqual: true, timeout: 5), "after Back")
    }

    /// Pauses the example and goes back to its first scene. The example plays on while the test
    /// waits for the app to become idle, which can take more than 30 s on a slow computer. Then
    /// the example shows a later scene or the practice page. "Next scene" on the last scene opens
    /// the practice page, which has no "Play", and "Back" closes the example only on the first
    /// scene. Gives false when the example does not play, as with Reduce Motion.
    @MainActor
    @discardableResult
    private func holdFirstScene(_ app: XCUIApplication) -> Bool {
        let first = app.staticTexts.matching(
            NSPredicate(format: "label BEGINSWITH %@", "Familiar voice.")
        ).firstMatch
        let pause = app.buttons["Pause"]
        var paused = false
        for _ in 0..<6 {
            if !paused, pause.wait(for: \.isHittable, toEqual: true, timeout: 3) {
                pause.tap()
                paused = true
            }
            if first.waitForExistence(timeout: 1) { break }
            app.buttons["Back"].tap()
        }
        XCTAssertTrue(first.exists, "first scene")
        return paused
    }

    @MainActor
    private func checkLocalGuide(_ app: XCUIApplication) {
        let guide = app.descendants(matching: .any)["phone.loss"].firstMatch
        XCTAssertTrue(guide.waitForExistence(timeout: 5))
        guide.tap()
        XCTAssertTrue(
            app.staticTexts.matching(
                NSPredicate(format: "label BEGINSWITH %@", "В локальном режиме")
            ).firstMatch.waitForExistence(timeout: 5)
        )
        capture(app, name: "settings-local")
        guide.tap()
    }

    /// True when `label` is one of the two Russian lines that the text-clipped check reports,
    /// while the screenshot shows each one in full, and `frame` holds it on one line. The label
    /// of the preview has an icon and a gap, 29 points, before its text and is 44 points high.
    nonisolated static func holdsMeasuredLine(
        _ label: String,
        in frame: CGRect,
        window: CGRect
    ) -> Bool {
        let holds = { (inset: CGFloat, padding: CGFloat, style: UIFont.TextStyle) in
            TrialInboxUITests.holdsText(
                label,
                in: frame,
                window: window,
                largeText: false,
                inset: inset,
                padding: padding,
                style: style
            )
        }
        switch label {
        case "Посмотреть черновик запроса о переводе": return holds(14.5, 11.5, .body)
        case "Тренировка. Сопряжение не выполняется.": return holds(0, 0, .subheadline)
        default: return false
        }
    }

    /// The negative probe of ``holdsMeasuredLine(_:in:window:)``: the frames of the audit reports
    /// hold their lines, and a narrower frame, a frame out of the window or another text does not
    /// pass.
    func testTheMeasuredLinesRejectClippedText() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let reported = [
            (
                "Посмотреть черновик запроса о переводе",
                CGRect(x: 32, y: 620.33, width: 370.67, height: 44)
            ),
            (
                "Тренировка. Сопряжение не выполняется.",
                CGRect(x: 16, y: 132, width: 305.34, height: 18)
            ),
        ]
        for (label, frame) in reported {
            let holds = { Self.holdsMeasuredLine($0, in: $1, window: window) }
            XCTAssertTrue(holds(label, frame), label)
            var narrow = frame
            narrow.size.width -= 4
            XCTAssertFalse(holds(label, narrow), label)
            XCTAssertFalse(holds(label, frame.offsetBy(dx: 300, dy: 0)), label)
            XCTAssertFalse(holds("Новые коды", frame), label)
        }
    }

    /// Runs the full audit. The text-clipped check measures a wrapped text at its own frame width,
    /// so it can report a text in the feedback that the screen shows in full. The feedback element
    /// combines these texts, and the test reads its full label. The check ignores a text only if
    /// its label is part of that label and its frame is inside the feedback element.
    @MainActor
    private func audit(_ app: XCUIApplication, feedback: XCUIElement) throws {
        let label = feedback.label
        try auditInClearView(app) { issue in
            guard issue.auditType == .textClipped, let element = issue.element else {
                return false
            }
            let text = element.label
            if Self.holdsMeasuredLine(text, in: element.frame, window: app.windows.firstMatch.frame)
            {
                return true
            }
            let frame = feedback.frame.insetBy(dx: -1, dy: -1)
            return !text.isEmpty && label.contains(text) && frame.contains(element.frame)
        }
    }
}
