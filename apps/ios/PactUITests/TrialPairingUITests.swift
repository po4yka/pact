// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The pairing of the trial path (ADR-049) with the scenarios `pairing` and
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

    /// The texts of the pairing that the audit reports as clipped on the
    /// simulator in Russian, while the screenshot shows each one in full.
    static let measuredClippedTexts: Set<String> = [
        "pairing.text", "pairing.camera.denied",
    ]

    /// The texts with such a report only in Russian at the default text size.
    static let measuredRussianTexts: Set<String> = [
        "deviceName.note", "pairing.camera.unsupported", "pairing.last.text", "pairing.name",
        "pairing.name.verified", "pairing.review.name", "pairing.review.person",
        "pairing.review.replyNote", "pairing.review.rights",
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
        let subheadline = ["deviceName.note", "pairing.review.replyNote"]
            .contains(element.identifier)
        let measuredRussian =
            configuration.russian && !configuration.largeText
            && measuredRussianTexts.contains(element.identifier)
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

    @MainActor
    func testTheFullPairingWithTheInProcessPeer() throws {
        for configuration in Self.configurations {
            let app = launch("pairing", configuration)
            try audit(app, "inbox", configuration, still: "inbox.pair")
            tap(app, "inbox.pair")
            try audit(app, "start", configuration, still: "pairing.start")
            typeDeviceName(app)
            tap(app, "pairing.start")
            try audit(app, "show-1", configuration, still: "pairing.show.scan")
            tap(app, "pairing.show.scan")
            checkName(app, "pairing.name")
            try audit(app, "review", configuration, still: "pairing.title")
            if configuration.name == "en" { checkDeferredRow(app) }
            tap(app, "pairing.review.confirm")
            tap(app, "pairing.show.scan", timeout: Self.pairingTimeout)
            checkName(app, "pairing.name.verified")
            try audit(app, "finish", configuration, still: "pairing.title")
            tap(app, "pairing.review.confirm")
            try audit(app, "show-5", configuration, still: "pairing.show.done")
            XCTAssertTrue(element(app, "pairing.close").exists)
            tap(app, "pairing.show.done")
            XCTAssertTrue(
                element(app, "inbox.empty").waitForExistence(timeout: Self.timeout),
                configuration.name
            )
            app.terminate()
        }
    }

    /// The other phone shows the first code: this phone shows two codes and confirms one time.
    @MainActor
    func testThePhoneThatScansFirstAddsTheContactWithTheLastCode() throws {
        for configuration in Self.configurations {
            let app = launch("pairing", configuration)
            tap(app, "inbox.pair")
            typeDeviceName(app)
            tap(app, "pairing.join")
            tap(app, "pairing.show.scan", timeout: Self.pairingTimeout)
            checkName(app, "pairing.name.verified")
            tap(app, "pairing.review.confirm")
            tap(app, "pairing.show.scan", timeout: Self.pairingTimeout)
            try audit(app, "added", configuration, still: "pairing.added.done")
            XCTAssertFalse(element(app, "pairing.close").exists)
            tap(app, "pairing.added.done")
            XCTAssertTrue(
                element(app, "inbox.empty").waitForExistence(timeout: Self.timeout),
                configuration.name
            )
            app.terminate()
        }
    }

    /// The clock is the only sign on the row, so VoiceOver must say what it means.
    @MainActor
    private func checkDeferredRow(_ app: XCUIApplication) {
        let row = NSPredicate(
            format: "label CONTAINS %@ AND label CONTAINS %@",
            "Contact check",
            "An answer within 24 hours is possible"
        )
        XCTAssertTrue(app.descendants(matching: .any).matching(row).firstMatch.exists)
    }

    @MainActor
    private func checkName(_ app: XCUIApplication, _ identifier: String) {
        let name = element(app, identifier)
        XCTAssertTrue(name.waitForExistence(timeout: Self.pairingTimeout), identifier)
        XCTAssertTrue(name.label.contains("Test iPhone"), name.label)
    }

    @MainActor
    func testTheTextsOfTheStepsMatchTheAgreedTexts() throws {
        let app = launch("pairing")
        tap(app, "inbox.pair")
        XCTAssertEqual(element(app, "pairing.title").label, "Pair with a contact")
        typeDeviceName(app)
        tap(app, "pairing.start")
        XCTAssertTrue(text(app, "Show this code").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(text(app, "Code 1 of 5").exists)
        XCTAssertEqual(element(app, "pairing.show.scan").label, "Scan the other code")
        XCTAssertEqual(element(app, "pairing.close").label, "Close pairing")
    }

    /// The close button drops an unfinished pairing. The inbox then offers a new one.
    @MainActor
    func testStopDropsThePairing() throws {
        let app = launch("pairing")
        tap(app, "inbox.pair")
        typeDeviceName(app)
        tap(app, "pairing.start")
        XCTAssertTrue(element(app, "pairing.show.scan").waitForExistence(timeout: Self.timeout))
        tap(app, "pairing.close")
        let stop = app.alerts["Stop this pairing?"]
        XCTAssertTrue(stop.waitForExistence(timeout: Self.timeout))
        stop.buttons["Stop pairing"].tap()
        tap(app, "inbox.pair")
        XCTAssertTrue(element(app, "pairing.start").waitForExistence(timeout: Self.timeout))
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
    /// the page is longer than one swipe.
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
            XCTAssertTrue(
                element(app, "pairing.show.scan").waitForExistence(timeout: Self.timeout),
                configuration.name
            )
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
    /// The texts and the frames that the audit reported on iOS 27.2: the first
    /// three in CI run 50448354979, the others in a local run on the same
    /// simulator model. Each of these texts shows in full on 2 or 3 lines in
    /// the screenshot of its run.
    private static let reportedTexts: [(String, CGRect)] = [
        (
            "Встретьтесь с человеком. Каждый телефон покажет код и отсканирует код на другом телефоне, затем вы сверите два кода.",
            CGRect(x: 40, y: 198.33, width: 351, height: 64.33)
        ),
        (
            "Коды различаются. Ничего не сохранено. Начните заново при встрече и сканируйте код прямо с другого телефона.",
            CGRect(x: 40, y: 198.33, width: 345, height: 64.33)
        ),
        (
            "Pact нужна камера, чтобы отсканировать код. Разрешите доступ к камере в настройках.",
            CGRect(x: 40, y: 226.33, width: 352.67, height: 64.33)
        ),
        (
            "Другой телефон назвал себя «\u{2068}Test iPhone\u{2069}». Pact ещё не проверил его ключи.",
            CGRect(x: 36, y: 198.33, width: 353, height: 42.33)
        ),
        (
            "Продолжайте, только если вы отсканировали коды прямо с телефона человека, который сейчас рядом с вами.",
            CGRect(x: 36, y: 252.67, width: 368, height: 64.33)
        ),
        (
            "Вы сможете отправлять друг другу эти запросы. Каждый ответ нужно подтвердить на телефоне, который отвечает.",
            CGRect(x: 36, y: 377, width: 355, height: 64.33)
        ),
        (
            "Pact проверил ключи телефона «\u{2068}Test iPhone\u{2069}».",
            CGRect(x: 36, y: 144.33, width: 301.67, height: 42.33)
        ),
    ]

    /// The negative probe of the measured exclusion: a frame that is too
    /// short, a frame for a smaller text size, a frame out of the window and
    /// an empty label are not excluded.
    func testTheMeasuredExclusionKeepsRealClipping() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let text = Self.reportedTexts[1].0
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
    }

    /// Each reported frame is excluded, and a frame that is one line shorter is
    /// not.
    func testTheReportedFramesHoldTheirTexts() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        for (label, frame) in Self.reportedTexts {
            XCTAssertTrue(
                Self.holdsInColumn(label, in: frame, window: window, largeText: false),
                label
            )
            var shorter = frame
            shorter.size.height -= 21.44
            XCTAssertFalse(
                Self.holdsInColumn(label, in: shorter, window: window, largeText: false),
                label
            )
        }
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
        check("Это устройство не поддерживает сканирование кодов.", style: .body, height: 42.33)
    }

    /// The frames that the audit reported for the show step on iOS 27.2: the
    /// first in CI run 50832891790, the other in a local run on the same
    /// simulator model. The screenshots show all the lines in full. A frame with
    /// one line less, and a frame outside the text column, are not excluded.
    func testTheShowStepExclusionKeepsRealClipping() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let reported: [(String, CGRect)] = [
            (
                "Дайте другому телефону отсканировать этот код с вашего экрана. Не отправляйте его фото.",
                CGRect(x: 16, y: 186.33, width: 398, height: 42.33)
            ),
            (
                "Этот телефон сохранил контакт. Другой телефон добавит вас, только когда отсканирует этот последний код. Нажмите кнопку, только когда другой телефон покажет, что добавил вас.",
                CGRect(x: 16, y: 236.67, width: 397, height: 86.33)
            ),
        ]
        for (text, frame) in reported {
            let holds: (CGRect, CGFloat) -> Bool = { frame, inset in
                Self.holdsInColumn(text, in: frame, window: window, largeText: false, inset: inset)
            }
            XCTAssertTrue(holds(frame, Self.showInset), text)
            XCTAssertFalse(holds(frame, Self.columnInset), text)
            var shorter = frame
            shorter.size.height -= 22
            XCTAssertFalse(holds(shorter, Self.showInset), text)
            XCTAssertFalse(holds(frame.offsetBy(dx: 20, dy: 0), Self.showInset), text)
        }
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
        tap(app, "pairing.show.scan")
        checkName(app, "pairing.name")
        waitUntilStill(element(app, "pairing.title"))
        capture(app, name: "pairing-review-max")
        tap(app, "pairing.review.confirm")
        tap(app, "pairing.show.scan", timeout: Self.pairingTimeout)
        checkName(app, "pairing.name.verified")
        tap(app, "pairing.review.confirm")
        XCTAssertTrue(element(app, "pairing.show.done").waitForExistence(timeout: Self.timeout))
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
