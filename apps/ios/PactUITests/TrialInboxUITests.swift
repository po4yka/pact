// SPDX-License-Identifier: MPL-2.0

import UIKit
import XCTest

/// The inbox and the send screen of the trial path (ADR-038) with the
/// scenarios of `UITestTrial`: an in-process peer plays the contact, and a
/// signer without a system prompt replaces the passcode prompt, which a
/// simulator test cannot answer. Each screen gets the accessibility audit
/// in English, in Russian, in the dark appearance and at large text, with
/// the exclusions of `auditInClearView` and two measured exclusions: see
/// `isMeasuredClippedReport` and `isMeasuredDynamicTypeReport`.
nonisolated final class TrialInboxUITests: XCTestCase, RequestFlowTesting {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    private func launch(
        _ scenario: String,
        _ configuration: FlowConfiguration = FlowConfiguration(name: "en")
    )
        -> XCUIApplication
    {
        launch(configuration, extra: ["-PactUITestTrial", scenario])
    }

    @MainActor
    func testAuditOfTheInboxStatesEnglish() throws {
        try auditInboxStates(FlowConfiguration(name: "en"))
    }

    @MainActor
    func testAuditOfTheInboxStatesRussian() throws {
        try auditInboxStates(FlowConfiguration(name: "ru", russian: true))
    }

    @MainActor
    func testAuditOfTheInboxStatesDark() throws {
        try auditInboxStates(FlowConfiguration(name: "dark", dark: true))
    }

    @MainActor
    func testAuditOfTheInboxStatesLargeText() throws {
        try auditInboxStates(FlowConfiguration(name: "ax", largeText: true))
    }

    @MainActor
    private func auditInboxStates(_ configuration: FlowConfiguration) throws {
        for (scenario, identifier) in [
            ("noPasscode", "requests.passcode"),
            ("noContact", "inbox.noContact"),
            ("paired", "inbox.empty"),
            ("incoming", "inbox.incoming"),
        ] {
            let app = launch(scenario, configuration)
            if scenario == "incoming" {
                let back = app.navigationBars.buttons.firstMatch
                XCTAssertTrue(back.waitForExistence(timeout: Self.timeout))
                back.tap()
            }
            XCTAssertTrue(
                element(app, identifier).waitForExistence(timeout: Self.timeout),
                "\(scenario) \(configuration.name)"
            )
            waitUntilStill(element(app, identifier))
            if scenario == "incoming", configuration.name == "en" {
                assertIncomingCardNamesItsRequest(app)
            }
            capture(app, name: "trial-\(scenario)-\(configuration.name)")
            try auditInClearView(app) { issue in
                Self.isMeasuredClippedReport(issue, app: app, configuration: configuration)
                    || Self.isMeasuredDynamicTypeReport(issue)
                    || Self.isPairingHintReport(issue, app, configuration)
            }
            app.terminate()
        }
    }

    @MainActor
    func testConfirmingTheEndEndsTheSession() throws {
        let app = launch("paired")
        let end = element(app, "inbox.endSession")
        XCTAssertTrue(end.waitForExistence(timeout: Self.timeout))
        scrollTo(end, in: app)
        end.tap()
        let confirm = element(app, "inbox.endConfirmation.action")
        XCTAssertTrue(confirm.waitForExistence(timeout: Self.timeout))
        waitUntilStill(confirm)
        capture(app, name: "trial-end-confirmation")
        try auditInClearView(app)
        confirm.tap()
        XCTAssertTrue(element(app, "inbox.noContact").waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(element(app, "inbox.endSession").exists)
    }

    @MainActor
    func testCancellingTheEndKeepsTheSession() throws {
        let app = launch("paired", FlowConfiguration(name: "ru", russian: true, dark: true))
        let end = element(app, "inbox.endSession")
        XCTAssertTrue(end.waitForExistence(timeout: Self.timeout))
        scrollTo(end, in: app)
        end.tap()
        let cancel = element(app, "inbox.endConfirmation.cancel")
        XCTAssertTrue(cancel.waitForExistence(timeout: Self.timeout))
        XCTAssertEqual(cancel.label, "Отмена")
        waitUntilStill(cancel)
        capture(app, name: "trial-end-confirmation-ru-dark")
        try auditInClearView(app)
        cancel.tap()
        XCTAssertTrue(element(app, "inbox.empty").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(element(app, "inbox.endSession").exists)
    }

    @MainActor
    func testTheEndConfirmationHasTheEndAndTheCancelAction() throws {
        let app = launch("paired")
        let end = element(app, "inbox.endSession")
        XCTAssertTrue(end.waitForExistence(timeout: Self.timeout))
        scrollTo(end, in: app)
        end.tap()
        let action = element(app, "inbox.endConfirmation.action")
        XCTAssertTrue(action.waitForExistence(timeout: Self.timeout))
        XCTAssertEqual(action.label, "End session")
        XCTAssertEqual(element(app, "inbox.endConfirmation.cancel").label, "Cancel")
        XCTAssertTrue(
            element(app, "inbox.endConfirmation.message").label.hasPrefix(
                "Pact forgets the paired device"
            )
        )
    }

    /// The answer of an approval: "Send the answer" first, then the send
    /// screen, then the full explanation before the first share. Cancel
    /// shares nothing.
    @MainActor
    func testTheSignedAnswerLeadsToTheSendScreenAndTheExplanationEnglish() throws {
        try checkSignedAnswer(FlowConfiguration(name: "en"))
    }

    @MainActor
    func testTheSignedAnswerLeadsToTheSendScreenAndTheExplanationRussian() throws {
        try checkSignedAnswer(FlowConfiguration(name: "ru", russian: true))
    }

    @MainActor
    func testTheSignedAnswerLeadsToTheSendScreenAndTheExplanationDark() throws {
        try checkSignedAnswer(FlowConfiguration(name: "dark", dark: true))
    }

    @MainActor
    func testTheSignedAnswerLeadsToTheSendScreenAndTheExplanationLargeText() throws {
        try checkSignedAnswer(FlowConfiguration(name: "ax", largeText: true))
    }

    @MainActor
    private func checkSignedAnswer(_ configuration: FlowConfiguration) throws {
        let app = launch("incoming", configuration)
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
        let decline = element(app, "review.decision.decline")
        scrollTo(decline, in: app)
        XCTAssertTrue(decline.waitForExistence(timeout: Self.timeout), configuration.name)
        decline.tap()
        let send = element(app, "flow.committed.send")
        XCTAssertTrue(send.waitForExistence(timeout: Self.timeout), configuration.name)
        waitUntilStill(send)
        capture(app, name: "trial-signed-\(configuration.name)")
        try auditInClearView(app) { issue in
            Self.isMeasuredDynamicTypeReport(issue)
                || Self.isFingerprintReport(issue, app, configuration)
        }
        send.tap()
        let action = element(app, "send.action")
        XCTAssertTrue(action.waitForExistence(timeout: Self.timeout))
        scrollTo(action, in: app)
        waitUntilStill(action)
        XCTAssertTrue(action.isHittable)
        checkDeliveryNotice(app, configuration)
        capture(app, name: "trial-send-\(configuration.name)")
        try auditInClearView(app) { issue in
            Self.isMeasuredClippedReport(issue, app: app, configuration: configuration)
                || Self.isMeasuredDynamicTypeReport(issue)
        }
        action.tap()
        let cancel = element(app, "send.explanation.cancel")
        XCTAssertTrue(cancel.waitForExistence(timeout: Self.timeout))
        waitUntilStill(cancel)
        capture(app, name: "trial-explanation-\(configuration.name)")
        try auditInClearView(app)
        cancel.tap()
        XCTAssertTrue(action.waitForExistence(timeout: Self.timeout))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(element(app, "inbox.answer").waitForExistence(timeout: Self.timeout))
        app.terminate()
    }

    @MainActor
    func testAContactCheckWaitsForTheAnswer() throws {
        let app = launch("paired")
        let check = element(app, "inbox.sendContactCheck")
        XCTAssertTrue(check.waitForExistence(timeout: Self.timeout))
        check.tap()
        XCTAssertTrue(element(app, "send.action").waitForExistence(timeout: Self.timeout))
        app.navigationBars.buttons.firstMatch.tap()
        XCTAssertTrue(element(app, "inbox.outgoing").waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(element(app, "inbox.sendContactCheck").exists)
        capture(app, name: "trial-outgoing")
        try auditInClearView(app) { Self.isMeasuredDynamicTypeReport($0) }
    }

    /// The paste control reads the clipboard only when the user taps it.
    @MainActor
    func testPasteOpensTheRequestOfThePeer() throws {
        let app = launch("pasteboard")
        let paste = element(app, "inbox.paste")
        XCTAssertTrue(paste.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(element(app, "inbox.empty").waitForExistence(timeout: Self.timeout))
        paste.tap()
        XCTAssertTrue(element(app, "review.header").waitForExistence(timeout: Self.timeout))
    }

    /// The texts that the text-clipped check reports in Russian only, which the
    /// screenshots show in full. The first three are in a section footer. The body
    /// font is the largest font of these three, so the measurement is
    /// conservative. The note of the contact check is a list row in the footnote
    /// font, so its measurement uses that font and the padding of the row.
    static let measuredClippedTexts: Set<String> = [
        "inbox.noContact", "send.format", "send.deliveryNotice", contactCheckNote,
    ]

    static let contactCheckNote = "inbox.contactCheckNote"

    /// The padding above and below the text of the note in its row. On iOS 27.2
    /// the row is 99.67 pt high and its 4 footnote lines are 72 pt high.
    static let noteRowPadding: CGFloat = 13.5

    /// The horizontal inset of the text in its footer frame, on each side.
    static let footerInset: CGFloat = 20

    /// The difference in height that the rounding of a frame to the pixel grid
    /// can cause. It is much less than the height of one line.
    static let pixelTolerance: CGFloat = 0.5

    /// True for a "Text clipped" report on a text of `measuredClippedTexts` that
    /// its frame holds in full. The check measures the label with the body font
    /// of the text size of `configuration`, at the width that the footer gives
    /// the text. The frame must be in the window and at least as tall as the
    /// measured text. Each other report stays a failure.
    @MainActor
    static func isMeasuredClippedReport(
        _ issue: XCUIAccessibilityAuditIssue,
        app: XCUIApplication,
        configuration: FlowConfiguration
    ) -> Bool {
        guard issue.auditType == .textClipped, let element = issue.element,
            measuredClippedTexts.contains(element.identifier)
        else { return false }
        let note = element.identifier == contactCheckNote
        return holdsText(
            element.label,
            in: element.frame,
            window: app.windows.firstMatch.frame,
            largeText: configuration.largeText,
            padding: note ? noteRowPadding : 0,
            style: note ? .footnote : .body
        )
    }

    /// In Russian, the audit of the empty inbox reports "Text clipped" without an element. The
    /// report is for the pairing hint: with a hint of one line and the same button, the audit has
    /// no report. The check ignores it only if the frame of the hint holds the text in full.
    @MainActor
    static func isPairingHintReport(
        _ issue: XCUIAccessibilityAuditIssue,
        _ app: XCUIApplication,
        _ configuration: FlowConfiguration
    ) -> Bool {
        let hint = app.descendants(matching: .any)["inbox.noContact"].firstMatch
        return issue.element == nil && issue.auditType == .textClipped
            && configuration.russian && !configuration.largeText && hint.exists
            && holdsText(
                hint.label,
                in: hint.frame,
                window: app.windows.firstMatch.frame,
                largeText: false
            )
    }

    /// True when `frame`, less `padding` above and below, is in `window` and is at
    /// least as tall as `label` in the font of `style`, at the frame width less
    /// `inset` on each side. SwiftUI sets 3
    /// body lines in 64.33 pt: the measurement without the leading of the font
    /// gives 64.29 pt, and with the leading 66 pt. Thus the measurement does not
    /// add the leading and is not rounded up, and `pixelTolerance` permits the
    /// rounding of the frame to the pixel grid. One line more is 22 pt.
    nonisolated static func holdsText(
        _ label: String,
        in frame: CGRect,
        window: CGRect,
        largeText: Bool,
        inset: CGFloat = footerInset,
        padding: CGFloat = 0,
        style: UIFont.TextStyle = .body,
        design: UIFontDescriptor.SystemDesign = .default
    ) -> Bool {
        guard !label.isEmpty, window.contains(frame) else { return false }
        let category: UIContentSizeCategory = largeText ? .accessibilityExtraExtraLarge : .large
        let standard: UIFont = .preferredFont(
            forTextStyle: style,
            compatibleWith: UITraitCollection(preferredContentSizeCategory: category)
        )
        guard let descriptor = standard.fontDescriptor.withDesign(design) else { return false }
        let font = UIFont(descriptor: descriptor, size: 0)
        let width: CGFloat = frame.width - 2 * inset
        guard width > 0 else { return false }
        let needed: CGRect = (label as NSString).boundingRect(
            with: CGSize(width: width, height: .greatestFiniteMagnitude),
            options: [.usesLineFragmentOrigin],
            attributes: [.font: font],
            context: nil
        )
        return needed.height <= frame.height - 2 * padding + pixelTolerance
    }

    /// The texts with a measured Dynamic Type report on the inbox of a paired
    /// contact. The report follows the position of a text, not its font. On iOS
    /// 27.2, "Payment request" passes at y = 308, without the note of the contact
    /// check above it, and gets the report at y = 390, below the note. The paste
    /// note passes without the note of the contact check, and gets the report at
    /// y = 506. The fingerprint gets the report because the audit makes the text larger, and
    /// `ViewThatFits` then replaces the text with one that has fewer groups on a line. The same
    /// text without `ViewThatFits` passes. ``testTheInboxRowsGrowWithTheTextSize()`` measures that
    /// each of these texts follows the text size.
    static let measuredDynamicTypeTexts: Set<String> = [
        "inbox.payment", "inbox.pasteNote", "fingerprint.text",
    ]

    /// True for the "partially unsupported" report on a text of
    /// `measuredDynamicTypeTexts`. A fixed font gives "unsupported" at the same
    /// position, and that report stays a failure.
    static func isMeasuredDynamicTypeReport(_ report: String, identifier: String) -> Bool {
        report == RequestFlowAuditUITests.partialDynamicType
            && measuredDynamicTypeTexts.contains(identifier)
    }

    @MainActor
    static func isMeasuredDynamicTypeReport(_ issue: XCUIAccessibilityAuditIssue) -> Bool {
        issue.auditType == .dynamicType
            && isMeasuredDynamicTypeReport(
                issue.compactDescription,
                identifier: issue.element?.identifier ?? ""
            )
    }
}

extension TrialInboxUITests {
    /// At the large text size, the audit of a signed answer reports "Text clipped" without an
    /// element. The report is for the fingerprint: without the fingerprint, or without its
    /// `ViewThatFits`, the audit has no report. The check ignores it only if the frame of the
    /// fingerprint holds all its lines.
    @MainActor
    static func isFingerprintReport(
        _ issue: XCUIAccessibilityAuditIssue,
        _ app: XCUIApplication,
        _ configuration: FlowConfiguration
    ) -> Bool {
        let fingerprint = app.staticTexts["fingerprint.text"].firstMatch
        return issue.element == nil && issue.auditType == .textClipped
            && configuration.largeText && fingerprint.exists
            && holdsFingerprint(
                fingerprint.label,
                in: fingerprint.frame,
                window: app.windows.firstMatch.frame
            )
    }

    nonisolated static func holdsFingerprint(
        _ label: String,
        in frame: CGRect,
        window: CGRect
    ) -> Bool {
        holdsText(
            label,
            in: frame,
            window: window,
            largeText: true,
            inset: -pixelTolerance,
            design: .monospaced
        )
    }

    /// The measured exclusion accepts the reported Russian texts at their
    /// reported frames, and rejects a frame that is too short or outside the
    /// window, and a text that is too long for its frame.
    func testTheMeasuredClippedExclusionRejectsClippedText() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let noContact =
            "Выполните сопряжение с контактом при личной встрече, чтобы отправлять и получать запросы."
        let format = "Формат сообщения — кандидат."
        let noContactFrame = CGRect(x: 20, y: 151, width: 400, height: 78.33)
        let formatFrame = CGRect(x: 20, y: 245.33, width: 400, height: 32)
        XCTAssertTrue(
            Self.holdsText(noContact, in: noContactFrame, window: window, largeText: false)
        )
        XCTAssertTrue(Self.holdsText(format, in: formatFrame, window: window, largeText: false))
        var short = noContactFrame
        short.size.height = 40
        XCTAssertFalse(Self.holdsText(noContact, in: short, window: window, largeText: false))
        XCTAssertFalse(
            Self.holdsText(noContact, in: noContactFrame, window: window, largeText: true)
        )
        XCTAssertFalse(
            Self.holdsText(
                String(repeating: noContact + " ", count: 2),
                in: noContactFrame,
                window: window,
                largeText: false
            )
        )
        var outside = formatFrame
        outside.origin.y = 940
        XCTAssertFalse(Self.holdsText(format, in: outside, window: window, largeText: false))
        XCTAssertFalse(Self.holdsText("", in: formatFrame, window: window, largeText: false))
    }

    /// The exclusion accepts the note of the contact check at its reported frame,
    /// and rejects a row that is one footnote line shorter.
    func testTheNoteExclusionRejectsARowThatLosesALine() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let note =
            "При проверке контакта другой телефон должен подтвердить, что это тот же телефон, "
            + "с которым выполнено сопряжение. Она не определяет, кто держит телефон в руках."
        let holds: (CGRect) -> Bool = { frame in
            Self.holdsText(
                note,
                in: frame,
                window: window,
                largeText: false,
                padding: Self.noteRowPadding,
                style: .footnote
            )
        }
        let frame = CGRect(x: 20, y: 308, width: 400, height: 99.67)
        XCTAssertTrue(holds(frame))
        var short = frame
        short.size.height -= 18
        XCTAssertFalse(holds(short))
        XCTAssertFalse(holds(frame.offsetBy(dx: 0, dy: 600)))
    }

    /// The exclusion accepts the fingerprint at its reported frame, and rejects a frame that is
    /// one line shorter or one character narrower.
    func testTheFingerprintExclusionRejectsAClippedFingerprint() {
        let window = CGRect(x: 0, y: 0, width: 440, height: 956)
        let label = Array(repeating: "0421 8b6c", count: 8).joined(separator: "\n")
        let frame = CGRect(x: 61.67, y: 361.33, width: 261.67, height: 448.33)
        XCTAssertTrue(Self.holdsFingerprint(label, in: frame, window: window))
        var short = frame
        short.size.height -= 56
        XCTAssertFalse(Self.holdsFingerprint(label, in: short, window: window))
        var narrow = frame
        narrow.size.width -= 29
        XCTAssertFalse(Self.holdsFingerprint(label, in: narrow, window: window))
    }

    /// A fixed font, and a partial report on another text, stay failures.
    func testTheDynamicTypeExclusionRejectsAFixedFontAndOtherTexts() {
        let partial = RequestFlowAuditUITests.partialDynamicType
        let fixed = "Dynamic Type font sizes are unsupported"
        for identifier in Self.measuredDynamicTypeTexts {
            XCTAssertTrue(Self.isMeasuredDynamicTypeReport(partial, identifier: identifier))
            XCTAssertFalse(Self.isMeasuredDynamicTypeReport(fixed, identifier: identifier))
        }
        for identifier in ["", "inbox.sendContactCheck", "inbox.contactCheckNote", "inbox.empty"] {
            XCTAssertFalse(Self.isMeasuredDynamicTypeReport(partial, identifier: identifier))
        }
    }

    /// Each text of `measuredDynamicTypeTexts` is taller at the accessibility size
    /// XXL than at the default size, so it follows Dynamic Type.
    @MainActor
    func testTheInboxRowsGrowWithTheTextSize() {
        let review: Set<String> = ["fingerprint.text"]
        checkGrowth(of: Self.measuredDynamicTypeTexts.subtracting(review), "paired", "inbox.empty")
        checkGrowth(of: review, "incoming", "review.header")
    }

    @MainActor
    private func checkGrowth(of texts: Set<String>, _ scenario: String, _ ready: String) {
        var heights: [String: CGFloat] = [:]
        for large in [false, true] {
            let app = launch(scenario, FlowConfiguration(name: "size", largeText: large))
            XCTAssertTrue(element(app, ready).waitForExistence(timeout: Self.timeout))
            for identifier in texts.sorted() {
                let item = element(app, identifier)
                scrollTo(item, in: app)
                let height = item.frame.height
                if let normal = heights[identifier] {
                    XCTAssertGreaterThan(height, normal * 1.5, identifier)
                } else {
                    XCTAssertGreaterThan(height, 0, identifier)
                }
                heights[identifier] = height
            }
            app.terminate()
        }
    }

    /// VoiceOver reads the texts of the incoming card as one element, and it does not read the
    /// direction. CI does not run this test: on the GitHub runner, VoiceOver refuses each
    /// navigation command. `Pact.xctestplan` skips it, and `apps/ios/voiceover.sh` runs it with
    /// `PactVoiceOver.xctestplan`.
    @available(iOS 27.0, *)
    @MainActor
    func testVoiceOverReadsTheIncomingCardWithoutItsDirection() throws {
        let app = launch("incoming")
        let back = app.navigationBars.buttons.firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: Self.timeout))
        back.tap()
        XCTAssertTrue(app.buttons["inbox.incoming"].waitForExistence(timeout: Self.timeout))
        let voiceOver = XCUIDevice.shared.voiceOverService
        addTeardownBlock { @MainActor in
            if voiceOver.isEnabled { _ = try? voiceOver.disable() }
        }
        try voiceOver.enable()

        var utterances = [(try? voiceOver.currentSpeech())?.utterance].compactMap { $0 }
        while utterances.count < 25 {
            let next = try voiceOver.moveForward().utterance
            if next == utterances.last { break }
            utterances.append(next)
        }

        XCTAssertTrue(
            utterances.contains {
                $0.hasPrefix("Contact check from") && $0.contains("The request ends")
            },
            "VoiceOver did not read the texts of the incoming card as one element: \(utterances)"
        )
        XCTAssertFalse(
            utterances.contains { $0.localizedCaseInsensitiveContains("arrow") },
            "VoiceOver reads the direction: \(utterances)"
        )
    }

    /// The button of the incoming card names its request, because the card can have more buttons.
    @MainActor
    private func assertIncomingCardNamesItsRequest(_ app: XCUIApplication) {
        let button: XCUIElement = app.buttons["inbox.incoming"]
        XCTAssertTrue(button.exists, "The incoming card has no button")
        XCTAssertTrue(
            button.label.hasPrefix("Review the request. Contact check from"),
            button.label
        )
    }

    /// Waits until the frame of `element` is the same in two reads 0.3 s apart.
    /// A sheet or a page that still moves gives the audit scaled frames, and the
    /// audit then reports clipped text or partial Dynamic Type for text that
    /// shows in full when the motion ends.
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

extension TrialInboxUITests {
    @MainActor
    private func checkDeliveryNotice(_ app: XCUIApplication, _ configuration: FlowConfiguration) {
        let notice = element(app, "send.deliveryNotice").label
        XCTAssertEqual(
            notice,
            configuration.russian
                ? "Стороннее приложение видит, кому вы отправляете данные Pact."
                : "The other app sees who receives your Pact data."
        )
    }
}
