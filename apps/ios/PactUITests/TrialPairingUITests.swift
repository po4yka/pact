// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The pairing of the trial path (ADR-038) with the scenarios `pairing` and
/// `pairingNoCamera` of `UITestTrial`: a second trial engine in the process
/// plays the other phone. The simulator has no camera, so the scanner slot
/// gives the QR texts of the peer, and the peer reads the QR texts of this
/// phone; both go through the QR codec of the core. The QR image and the
/// live camera are not in this test. Each step gets the accessibility audit
/// in English, in Russian, in the dark appearance and at large text, with
/// the exclusions of `auditInClearView`, the measured exclusion of this
/// class (see `isMeasuredClippedReport`) and, for the inbox before and
/// after the pairing, the measured exclusion of `TrialInboxUITests`.
nonisolated final class TrialPairingUITests: XCTestCase, RequestFlowTesting {
    override func setUp() {
        continueAfterFailure = false
    }

    private static let configurations = [
        FlowConfiguration(name: "en"),
        FlowConfiguration(name: "ru", russian: true),
        FlowConfiguration(name: "dark", dark: true),
        FlowConfiguration(name: "ax", largeText: true),
    ]

    /// A scan reads all parts of the peer in about 2 s; the core needs time
    /// for the keys of each engine.
    private static let pairingTimeout: TimeInterval = 30

    @MainActor
    private func launch(
        _ scenario: String,
        _ configuration: FlowConfiguration = FlowConfiguration(name: "en")
    ) -> XCUIApplication {
        launch(configuration, extra: ["-PactUITestTrial", scenario])
    }

    @MainActor
    private func tap(_ app: XCUIApplication, _ identifier: String, timeout: TimeInterval = timeout)
    {
        let target = element(app, identifier)
        if !target.waitForExistence(timeout: timeout) {
            for _ in 0..<12 where !target.exists { app.swipeUp() }
        }
        XCTAssertTrue(target.exists, identifier)
        scrollTo(target, in: app)
        XCTAssertTrue(target.wait(for: \.isEnabled, toEqual: true, timeout: timeout), identifier)
        target.tap()
    }

    /// Audits a step when its anchor is still. Each step that does not show an
    /// animated code also waits until the window is drawn: in CI run 50465674761
    /// the audit of the decision sheet ran while the sheet still dimmed the page
    /// behind it, and reported that page text as potentially inaccessible. The
    /// code of a show step changes all the time, so that step does not wait.
    @MainActor
    private func audit(
        _ app: XCUIApplication,
        _ step: String,
        _ configuration: FlowConfiguration,
        still identifier: String
    ) throws {
        let anchor = element(app, identifier)
        XCTAssertTrue(anchor.waitForExistence(timeout: Self.timeout), identifier)
        waitUntilStill(anchor)
        if !step.hasPrefix("show-") {
            Self.waitUntilDrawn(app.windows.firstMatch)
        }
        capture(app, name: "pairing-\(step)-\(configuration.name)")
        try auditInClearView(app) { issue in
            if issue.element == nil {
                return self.isPairingHintReport(issue, app, step, configuration)
            }
            return Self.isMeasuredClippedReport(
                issue,
                app: app,
                configuration: configuration,
                inset: step.hasPrefix("show-") ? Self.showInset : Self.columnInset
            )
                || TrialInboxUITests.isMeasuredClippedReport(
                    issue,
                    app: app,
                    configuration: configuration
                )
        }
    }

    /// Both exchanges, both comparisons, the decision and the wait, then
    /// the inbox has the contact. Each step gets the audit.
    /// The texts of the pairing that the audit reports as clipped on the
    /// simulator in Russian, while the screenshot shows each one in full.
    static let measuredClippedTexts: Set<String> = [
        "pairing.text", "pairing.stopped.text", "pairing.camera.denied",
        "pairing.compare.text",
    ]

    /// The inset of a pairing text from each edge of the window in a compact
    /// width: 16 points of the page (`PairingPage.margin`, the edge of an
    /// inset-grouped list) and 20 points of the card. The UI tests run on
    /// iPhone simulators only, which have a compact width in portrait.
    static let columnInset: CGFloat = 36

    /// The inset of the text of the show step in a compact width: only the 16
    /// points of the page, because this step has no card.
    static let showInset: CGFloat = 16

    /// True for a "Text clipped" report on a text of `measuredClippedTexts`
    /// that its frame holds in full. The audit gives the frame of the lines,
    /// which is only as wide as the longest line, so the check measures the
    /// label at the width of the text column with the font of the text
    /// size of `configuration`. Each other report stays a failure.
    @MainActor
    static func isMeasuredClippedReport(
        _ issue: XCUIAccessibilityAuditIssue,
        app: XCUIApplication,
        configuration: FlowConfiguration,
        inset: CGFloat
    ) -> Bool {
        guard issue.auditType == .textClipped, let element = issue.element else { return false }
        let subheadline = ["pairing.compare.hint", "deviceName.note"].contains(element.identifier)
        let measuredRussian =
            configuration.russian && !configuration.largeText
            && (subheadline || element.identifier == "pairing.camera.unsupported")
        guard measuredClippedTexts.contains(element.identifier) || measuredRussian else {
            return false
        }
        return holdsInColumn(
            element.label,
            in: element.frame,
            window: app.windows.firstMatch.frame,
            largeText: configuration.largeText,
            inset: inset,
            style: subheadline ? .subheadline : .body
        )
    }

    /// True when `frame` is in the text column of `window` and is at least
    /// as tall as `label` at the column width.
    nonisolated static func holdsInColumn(
        _ label: String,
        in frame: CGRect,
        window: CGRect,
        largeText: Bool,
        inset: CGFloat = columnInset,
        style: UIFont.TextStyle = .body
    ) -> Bool {
        let column = CGRect(
            x: window.minX + inset,
            y: frame.minY,
            width: window.width - 2 * inset,
            height: frame.height
        )
        guard column.insetBy(dx: -1, dy: 0).contains(frame) else { return false }
        return TrialInboxUITests.holdsText(
            label,
            in: column,
            window: window,
            largeText: largeText,
            inset: 0,
            style: style
        )
    }

    /// The negative probe of the measured exclusion: a frame that is too
    /// short, a frame for a smaller text size, a frame out of the window and
    /// an empty label are not excluded. The probe also uses the frames that the
    /// audit reported on iOS 27.2 in CI run 50448354979. Each of these texts
    /// shows in full on 3 lines in the screenshot of that run.
    func testTheMeasuredExclusionKeepsRealClipping() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let text =
            "Коды различаются. Ничего не сохранено. Начните заново при встрече и сканируйте код прямо с другого телефона."
        let font: UIFont = .preferredFont(
            forTextStyle: .body,
            compatibleWith: UITraitCollection(preferredContentSizeCategory: .large)
        )
        let needed: CGRect = (text as NSString).boundingRect(
            with: CGSize(width: 360, height: CGFloat.greatestFiniteMagnitude),
            options: [.usesLineFragmentOrigin],
            attributes: [.font: font],
            context: nil
        )
        let frame = CGRect(x: 40, y: 300, width: 345, height: ceil(needed.height))
        let holds: (String, CGRect, Bool) -> Bool = { label, frame, largeText in
            Self.holdsInColumn(label, in: frame, window: window, largeText: largeText)
        }
        XCTAssertTrue(holds(text, frame, false))
        var short = frame
        short.size.height -= 20
        XCTAssertFalse(holds(text, short, false))
        XCTAssertFalse(holds(text, frame, true))
        var outside = frame
        outside.origin.y = 940
        XCTAssertFalse(holds(text, outside, false))
        XCTAssertFalse(holds("", frame, false))
        var wide = frame
        wide.size.width = 380
        XCTAssertFalse(holds(text, wide, false))
        let reported: [(String, CGRect)] = [
            (
                "Встретьтесь с человеком. Каждый телефон покажет код и отсканирует код на другом телефоне, затем вы сверите два кода.",
                CGRect(x: 40, y: 198.33, width: 351, height: 64.33)
            ),
            (text, CGRect(x: 40, y: 198.33, width: 345, height: 64.33)),
            (
                "Pact нужна камера, чтобы отсканировать код. Разрешите доступ к камере в настройках.",
                CGRect(x: 40, y: 226.33, width: 352.67, height: 64.33)
            ),
        ]
        for (label, frame) in reported {
            XCTAssertTrue(holds(label, frame, false), label)
            var twoLines = frame
            twoLines.size.height = 42.89
            XCTAssertFalse(holds(label, twoLines, false), label)
        }
    }

    @MainActor
    func testTheFullPairingWithTheInProcessPeer() throws {
        for configuration in Self.configurations {
            let app = launch("pairing", configuration)
            try audit(app, "inbox", configuration, still: "inbox.pair")
            tap(app, "inbox.pair")
            try audit(app, "start", configuration, still: "pairing.start")
            typeDeviceName(app)
            tap(app, "pairing.start")
            for exchange in 1...2 {
                try audit(app, "show-\(exchange)", configuration, still: "pairing.show.scan")
                tap(app, "pairing.show.scan")
                tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
                let row = element(app, "pairing.row.1")
                XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
                XCTAssertFalse(row.isSelected)
                scrollTo(row, in: app)
                row.tap()
                XCTAssertTrue(row.wait(for: \.isSelected, toEqual: true, timeout: Self.timeout))
                try audit(app, "compare-\(exchange)", configuration, still: "pairing.title")
                tap(app, "pairing.compare.match")
            }
            try audit(app, "confirm", configuration, still: "pairing.confirm.message")
            XCTAssertTrue(
                element(app, "pairing.confirm.message").label.contains("Test iPhone"),
                configuration.name
            )
            tap(app, "pairing.confirm.action")
            try audit(app, "waiting", configuration, still: "pairing.waiting.done")
            XCTAssertFalse(element(app, "pairing.close").exists)
            tap(app, "pairing.waiting.done")
            XCTAssertTrue(
                element(app, "inbox.empty").waitForExistence(timeout: Self.timeout),
                configuration.name
            )
            app.terminate()
        }
    }

    @MainActor
    func testTheTextsOfTheStepsMatchTheAgreedTexts() throws {
        let app = launch("pairing")
        tap(app, "inbox.pair")
        XCTAssertEqual(element(app, "pairing.title").label, "Pair with a contact")
        typeDeviceName(app)
        tap(app, "pairing.start")
        XCTAssertTrue(text(app, "Show this code").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "Compare code 1 of 2").exists)
        XCTAssertEqual(element(app, "pairing.show.scan").label, "Scan the other code")
        XCTAssertEqual(element(app, "pairing.close").label, "Close pairing")
    }

    /// "The codes are different" ends the pairing calmly: the stop screen,
    /// and "Start again" opens the first step.
    @MainActor
    func testDifferentCodesStopThePairing() throws {
        for configuration in Self.configurations {
            let app = launch("pairing", configuration)
            tap(app, "inbox.pair")
            typeDeviceName(app)
            tap(app, "pairing.start")
            tap(app, "pairing.show.scan")
            tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
            tap(app, "pairing.compare.mismatch")
            try audit(app, "stopped", configuration, still: "pairing.stopped.again")
            if !configuration.russian {
                XCTAssertTrue(
                    element(app, "pairing.stopped.text").label.hasPrefix(
                        "The codes are different. Nothing was saved on this phone."
                    )
                )
            }
            tap(app, "pairing.stopped.again")
            XCTAssertTrue(element(app, "pairing.start").waitForExistence(timeout: Self.timeout))
            tap(app, "pairing.close")
            XCTAssertTrue(element(app, "inbox.pair").waitForExistence(timeout: Self.timeout))
            app.terminate()
        }
    }

    /// "Show my code" in the navigation bar of the scan step goes back to the
    /// code of this phone, so that the other phone can scan first.
    @MainActor
    func testShowMyCodeLeavesTheScan() throws {
        let app = launch("pairingNoCamera")
        tap(app, "inbox.pair")
        typeDeviceName(app)
        tap(app, "pairing.start")
        tap(app, "pairing.show.scan")
        let show = element(app, "pairing.scan.showCode")
        XCTAssertTrue(show.waitForExistence(timeout: Self.timeout))
        XCTAssertEqual(show.label, "Show my code")
        tap(app, "pairing.close")
        let stop = app.alerts["Stop this pairing?"]
        XCTAssertTrue(stop.waitForExistence(timeout: Self.timeout))
        stop.buttons["Continue pairing"].tap()
        XCTAssertTrue(stop.waitForNonExistence(timeout: Self.timeout))
        show.tap()
        XCTAssertTrue(element(app, "pairing.show.scan").waitForExistence(timeout: Self.timeout))
    }

    /// "Cancel" on the decision closes the sheet and returns to the second
    /// comparison. Nothing is saved: "Add contact" can still follow.
    @MainActor
    func testCancelOnTheDecisionReturnsToTheSecondComparison() throws {
        let app = launch("pairing")
        tap(app, "inbox.pair")
        typeDeviceName(app)
        tap(app, "pairing.start")
        for _ in 1...2 {
            tap(app, "pairing.show.scan")
            tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
            tap(app, "pairing.compare.match")
        }
        let add = element(app, "pairing.confirm.action")
        XCTAssertTrue(add.waitForExistence(timeout: Self.timeout))
        tap(app, "pairing.confirm.cancel")
        XCTAssertTrue(add.waitForNonExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "Compare code 2 of 2").waitForExistence(timeout: Self.timeout))
        tap(app, "pairing.compare.match")
        tap(app, "pairing.confirm.action")
        XCTAssertTrue(element(app, "pairing.waiting.done").waitForExistence(timeout: Self.timeout))
    }

    /// Without the camera, the scan step says why, and offers the settings.
    @MainActor
    func testTheScanWithoutTheCameraOffersTheSettings() throws {
        for configuration in Self.configurations {
            let app = launch("pairingNoCamera", configuration)
            tap(app, "inbox.pair")
            typeDeviceName(app)
            tap(app, "pairing.start")
            tap(app, "pairing.show.scan")
            try audit(app, "no-camera", configuration, still: "pairing.camera.settings")
            XCTAssertTrue(element(app, "pairing.camera.denied").exists)
            XCTAssertTrue(element(app, "pairing.scan.showCode").exists)
            app.terminate()
        }
    }

    /// Waits until the frame of `element` is the same in two reads 0.3 s
    /// apart, so that the audit sees no moving sheet or page.
    @MainActor
    private func waitUntilStill(_ element: XCUIElement) {
        var previous = element.frame
        for _ in 0..<20 {
            Thread.sleep(forTimeInterval: 0.3)
            let frame = element.frame
            if frame == previous { return }
            previous = frame
        }
        XCTFail("\(element.identifier) does not stop moving")
    }
}

extension TrialPairingUITests {
    /// The user changes the name of this phone before the first offer. A blank
    /// name shows its error next to the field and makes no offer. The keyboard
    /// moves the page, so the audit starts from the top again. With large text
    /// the page is longer than one swipe. After the first
    /// offer the name is fixed, so "Start again" shows no field.
    @MainActor
    func testTheNameOfThisPhoneIsCheckedBeforeTheOffer() throws {
        for configuration in Self.configurations {
            let app = launch("pairing", configuration)
            tap(app, "inbox.pair")
            let field = app.textFields["deviceName.field"].firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: Self.timeout))
            let error = element(app, "deviceName.error")
            XCTAssertFalse(error.exists, configuration.name)
            tap(app, "pairing.start")
            XCTAssertTrue(error.waitForExistence(timeout: Self.timeout), configuration.name)
            field.typeText("\n")
            XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: Self.timeout))
            for _ in 0..<3 { app.swipeDown() }
            try audit(app, "name-blank", configuration, still: "deviceName.error")
            tap(app, "pairing.start")
            XCTAssertTrue(error.exists, configuration.name)
            XCTAssertFalse(element(app, "pairing.show.scan").exists, configuration.name)

            field.typeText("Anna\n")
            XCTAssertTrue(error.waitForNonExistence(timeout: Self.timeout), configuration.name)
            tap(app, "pairing.start")
            tap(app, "pairing.show.scan")
            tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
            tap(app, "pairing.compare.mismatch")
            tap(app, "pairing.stopped.again")
            XCTAssertTrue(element(app, "pairing.start").waitForExistence(timeout: Self.timeout))
            XCTAssertFalse(field.exists, configuration.name)
            app.terminate()
        }
    }
}

extension TrialPairingUITests {
    @MainActor
    func testUnsupportedScannerExplainsWhyAndKeepsTheWayBack() throws {
        let configuration = FlowConfiguration(name: "ru", russian: true)
        let app = launch("pairingUnsupported", configuration)
        tap(app, "inbox.pair")
        typeDeviceName(app)
        tap(app, "pairing.start")
        tap(app, "pairing.show.scan")
        try audit(app, "unsupported", configuration, still: "pairing.camera.unavailable")
        XCTAssertFalse(element(app, "pairing.camera.settings").exists)
        XCTAssertFalse(element(app, "pairing.progress").exists)
        tap(app, "pairing.scan.showCode")
        XCTAssertTrue(element(app, "pairing.show.scan").waitForExistence(timeout: Self.timeout))
        app.terminate()
    }
}

extension TrialPairingUITests {
    func testRussianPairingLabelsNeedBothLinesOnThe17Pro() {
        let window = CGRect(x: 0, y: 0, width: 402, height: 874)
        func check(_ text: String, style: UIFont.TextStyle, height: CGFloat) {
            let frame = CGRect(x: 36, y: 174, width: 330, height: height)
            XCTAssertTrue(
                Self.holdsInColumn(text, in: frame, window: window, largeText: false, style: style)
            )
            XCTAssertFalse(
                Self.holdsInColumn(
                    text,
                    in: frame.insetBy(dx: 0, dy: 5),
                    window: window,
                    largeText: false,
                    style: style
                )
            )
        }
        check(
            "Коснитесь строки, чтобы не потерять место. Отметка не подтверждает совпадение.",
            style: .subheadline,
            height: 38
        )
        check("Это устройство не поддерживает сканирование кодов.", style: .body, height: 42.33)
    }

    /// The frame that the audit reported for the show step on iOS 27.2 in CI run
    /// 50832891790, where the screenshot shows both lines in full. A frame with
    /// one line less, and a frame outside the text column, are not excluded.
    func testTheShowStepExclusionKeepsRealClipping() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let text =
            "Дайте другому телефону отсканировать этот код с вашего экрана. Не отправляйте его фото."
        let frame = CGRect(x: 16, y: 186.33, width: 398, height: 42.33)
        let holds: (CGRect, CGFloat) -> Bool = { frame, inset in
            Self.holdsInColumn(text, in: frame, window: window, largeText: false, inset: inset)
        }
        XCTAssertTrue(holds(frame, Self.showInset))
        XCTAssertFalse(holds(frame, Self.columnInset))
        var oneLine = frame
        oneLine.size.height = 20.33
        XCTAssertFalse(holds(oneLine, Self.showInset))
        XCTAssertFalse(holds(frame.offsetBy(dx: 20, dy: 0), Self.showInset))
    }

    @MainActor
    func testAddContactAtMaximumTextSize() throws {
        let app = launch(
            FlowConfiguration(name: "max"),
            extra: [
                "-PactUITestTrial", "pairing",
                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
            ]
        )
        tap(app, "inbox.pair")
        typeDeviceName(app)
        tap(app, "pairing.start")
        for _ in 1...2 {
            tap(app, "pairing.show.scan")
            tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
            tap(app, "pairing.compare.match")
        }
        let message = element(app, "pairing.confirm.message")
        XCTAssertTrue(message.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(message.label.contains("Test iPhone"))
        waitUntilStill(message)
        capture(app, name: "pairing-confirm-max")
        tap(app, "pairing.confirm.action")
        XCTAssertTrue(element(app, "pairing.waiting.done").waitForExistence(timeout: Self.timeout))
        app.terminate()
    }
}

extension TrialPairingUITests {
    /// In Russian, the audit of the empty inbox reports "Text clipped" without an element. The
    /// report is for the pairing hint: with a hint of one line and the same button, the audit has
    /// no report. The check ignores it only if the frame of the hint holds the text in full.
    @MainActor
    fileprivate func isPairingHintReport(
        _ issue: XCUIAccessibilityAuditIssue,
        _ app: XCUIApplication,
        _ step: String,
        _ configuration: FlowConfiguration
    ) -> Bool {
        let hint = element(app, "inbox.noContact")
        return step == "inbox" && issue.auditType == .textClipped
            && configuration.russian && !configuration.largeText && hint.exists
            && TrialInboxUITests.holdsText(
                hint.label,
                in: hint.frame,
                window: app.windows.firstMatch.frame,
                largeText: false
            )
    }
}
