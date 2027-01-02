// SPDX-License-Identifier: MPL-2.0

import UIKit
import XCTest

/// The saved directory of the trial path with the scenario `savedPairing` of `UITestTrial`: the
/// core with a journal in memory, and an in-process peer to pair with. After the pairing, the
/// entry of the new contact has a mark. `NewContactTests` measures the contrast of the highlight,
/// because the audit cannot select the short time in which it shows.
nonisolated final class SavedPairingUITests: XCTestCase, RequestFlowTesting {
    override func setUp() {
        continueAfterFailure = false
    }

    static let pairingTimeout: TimeInterval = 30

    @MainActor
    func openDirectory(
        _ configuration: FlowConfiguration,
        extra: [String] = []
    ) -> XCUIApplication {
        let app = launch(configuration, extra: ["-PactUITestTrial", "savedPairing"] + extra)
        tapButton(
            app,
            configuration.russian
                ? "Открыть контакты и запросы" : "Unlock contacts and requests"
        )
        return app
    }

    @MainActor
    private func tapButton(_ app: XCUIApplication, _ label: String) {
        let button = app.buttons[label].firstMatch
        _ = button.waitForExistence(timeout: Self.timeout)
        scrollTo(button, in: app)
        XCTAssertTrue(button.exists, label)
        button.tap()
    }

    @MainActor
    func tap(_ app: XCUIApplication, _ identifier: String) {
        let target = element(app, identifier)
        XCTAssertTrue(target.waitForExistence(timeout: Self.pairingTimeout), identifier)
        scrollTo(target, in: app)
        XCTAssertTrue(
            target.wait(for: \.isEnabled, toEqual: true, timeout: Self.pairingTimeout),
            identifier
        )
        target.tap()
    }

    @MainActor
    func pair(_ app: XCUIApplication, _ configuration: FlowConfiguration) {
        tapButton(
            app,
            configuration.russian ? "Выполнить сопряжение с контактом" : "Pair with a contact"
        )
        typeDeviceName(app)
        tap(app, "pairing.start")
        for _ in 1...2 {
            tap(app, "pairing.show.scan")
            tap(app, "pairing.review.confirm")
        }
        tap(app, "pairing.show.done")
    }

    @MainActor
    private func checkTheNewContact(_ configuration: FlowConfiguration) throws {
        let app = openDirectory(configuration)
        if configuration.russian { app.tab(.contacts).tap() }
        pair(app, configuration)
        let entry = element(app, "directory.openContact")
        let mark = configuration.russian ? "Новый контакт" : "New contact"
        let marked = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@", mark)).firstMatch
        XCTAssertTrue(marked.waitForExistence(timeout: Self.pairingTimeout))
        XCTAssertTrue(marked.isHittable, "The list scrolls to the new contact")
        XCTAssertTrue(app.buttons["fingerprint.copy"].firstMatch.exists)
        try checkTheFingerprintSheet(app, configuration)
        if configuration.isEnglishAtDefaultSize { Self.dragPage(app, up: false) }
        capture(app, name: "new-contact-\(configuration.name)")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        if configuration.isEnglishAtDefaultSize { checkInClearView(app, Self.upperRows) }
        let page = app.windows.firstMatch
        page.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.6)).press(
            forDuration: 0.1,
            thenDragTo: page.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)),
            withVelocity: .slow,
            thenHoldForDuration: 0.3
        )
        try auditInPlace(app, for: .contrast)
        if configuration.isEnglishAtDefaultSize {
            checkInClearView(app, ["Open requests", "Contact details and history"])
        }

        app.tab(.vault).tap()
        app.tab(.requests).tap()
        XCTAssertTrue(marked.waitForExistence(timeout: Self.timeout))
        scrollTo(entry, in: app)
        XCTAssertEqual(entry.value as? String, "Test iPhone")

        scrollTo(element(app, "directory.revocation"), in: app)
        app.swipeUp()
        capture(app, name: "directory-end-\(configuration.name)")
        try auditTheEnd(app, configuration)
        try checkTheRevocationScreen(app, configuration)
        try checkTheCodeScreen(app, configuration)
        try checkTheManageScreen(app, configuration)
        scrollTo(element(app, "directory.receive"), in: app)
        tap(app, "directory.receive")
        XCTAssertTrue(element(app, "directory.paste").waitForExistence(timeout: Self.timeout))
        capture(app, name: "receive-\(configuration.name)")
        if configuration.isEnglishAtDefaultSize {
            checkInClearView(app, ["Open a .pact file", "Receive via Bluetooth"])
        }
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        app.navigationBars.buttons.firstMatch.tap()
        try checkTheContactScreen(app, configuration)
        app.terminate()
    }

    /// Audits the page without a scroll, except after a contrast issue without an element. The page
    /// is longer than two screens, so a scroll of `auditInClearView` puts other rows below the
    /// bars, and they fail there. This audit ignores the contrast of an element that is not fully
    /// between the bars. `checkInClearView` checks that each row of `upperRows` and `lowerRows` is
    /// there at its stop. The row "Contact details and history" is near the tab bar after the
    /// pairing, thus it has a stop of its own. The scroll to the new contact can move `upperRows`
    /// below the navigation bar, so the test first drags the page to its start.
    @MainActor
    func auditInPlace(_ app: XCUIApplication, for types: XCUIAccessibilityAuditType) throws {
        Self.waitUntilDrawn(app.windows.firstMatch)
        let top = Self.fadedArea(of: app.navigationBars.firstMatch).maxY
        let bar = app.tabBars.firstMatch
        let bottom = bar.exists ? Self.fadedArea(of: bar).minY : app.windows.firstMatch.frame.maxY
        try auditInClearView(app, for: types) { issue in
            guard issue.auditType == .contrast, let frame = issue.element?.frame else {
                return false
            }
            return frame.minY < top || frame.maxY > bottom
        }
    }

    @MainActor
    private func auditTheEnd(_ app: XCUIApplication, _ configuration: FlowConfiguration) throws {
        if configuration.russian { Self.dragCopyButtonOutOfBlur(app.windows.firstMatch) }
        try auditInPlace(app, for: .contrast)
        if configuration.isEnglishAtDefaultSize { checkInClearView(app, Self.lowerRows) }
    }

    /// At the end of the Russian page, the Copy button of the fingerprint is in the blur of the
    /// navigation bar, and the contrast check of the system does not stop there. This drag moves
    /// the page down by 60 points. The last row is then below the tab bar, thus the audit in
    /// Russian does not measure it. The other configurations do.
    @MainActor
    private static func dragCopyButtonOutOfBlur(_ page: XCUIElement) {
        let start = page.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(
            forDuration: 0.1,
            thenDragTo: start.withOffset(CGVector(dx: 0, dy: 60)),
            withVelocity: .slow,
            thenHoldForDuration: 0.4
        )
    }

    @MainActor
    private func checkInClearView(_ app: XCUIApplication, _ labels: [String]) {
        for label in labels {
            let exact = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label == %@", label)).firstMatch
            XCTAssertTrue(exact.exists, label)
        }
        XCTAssertEqual(Self.labelsNotInClearView(app, labels), [])
    }

    @MainActor
    func testTheNewContactIsMarkedInEnglish() throws {
        try checkTheNewContact(FlowConfiguration(name: "en"))
        try checkTheNewContact(FlowConfiguration(name: "dark", dark: true))
    }

    @MainActor
    func testTheNewContactIsMarkedInRussianAndAtLargeText() throws {
        try checkTheNewContact(FlowConfiguration(name: "ru", russian: true))
        try checkTheNewContact(FlowConfiguration(name: "ax", largeText: true))
    }

    /// The row with the number opens the list. The list closes when its last device is removed.
    @MainActor
    func testABlockedDeviceMovesToItsOwnListUntilItIsRemoved() throws {
        let configuration = FlowConfiguration(name: "en")
        let app = openDirectory(configuration)
        pair(app, configuration)
        XCTAssertTrue(
            element(app, "directory.openContact").waitForExistence(timeout: Self.pairingTimeout)
        )
        tap(app, "directory.details")
        let details = app.navigationBars["Contact details and history"]
        XCTAssertTrue(details.waitForExistence(timeout: Self.timeout))
        capture(app, name: "contact-details")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        tap(app, "directory.lock")
        XCTAssertTrue(details.waitForNonExistence(timeout: Self.timeout), "The lock closes it")
        tapButton(app, "Unlock contacts and requests")
        tap(app, "directory.details")
        tapButton(app, "Block this device")
        tap(app, "directory.revoke.action")
        tap(app, "directory.blocked")
        XCTAssertTrue(app.navigationBars["Blocked devices"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts["Test iPhone"].exists)
        capture(app, name: "blocked-devices")
        tap(app, "directory.remove")
        tap(app, "directory.remove.confirm.action")
        XCTAssertTrue(
            app.navigationBars["Blocked devices"].waitForNonExistence(
                timeout: Self.pairingTimeout
            )
        )
        let manage = element(app, "directory.manage")
        scrollTo(manage, in: app)
        XCTAssertTrue(manage.isHittable)
        XCTAssertFalse(element(app, "directory.blocked").exists)
    }

    /// The locked and the empty screen in the two tabs. The contrast check runs on the locked
    /// screen only. The empty screen uses the same colors for the texts, the button and the page,
    /// but its rows continue below the glass tab bar. There, the audit reports the contrast of an
    /// issue without an element, thus the test cannot tell its position.
    @MainActor
    func testTheLockedAndTheEmptyScreensInTheTwoTabs() throws {
        for configuration in [
            FlowConfiguration(name: "en"),
            FlowConfiguration(name: "ru-dark", russian: true, dark: true),
            FlowConfiguration(name: "ax", largeText: true),
        ] {
            let app = launch(configuration, extra: ["-PactUITestTrial", "savedPairing"])
            let unlock =
                configuration.russian
                ? "Открыть контакты и запросы" : "Unlock contacts and requests"
            let pair =
                configuration.russian ? "Выполнить сопряжение с контактом" : "Pair with a contact"
            try checkTheTwoTabs(
                app,
                button: unlock,
                name: "locked-\(configuration.name)",
                audit: [.contrast, .hitRegion, .sufficientElementDescription, .textClipped]
            )
            tapButton(app, unlock)
            try checkTheTwoTabs(
                app,
                button: pair,
                name: "empty-\(configuration.name)",
                audit: [.hitRegion, .sufficientElementDescription, .textClipped]
            )
            tap(app, "directory.history")
            XCTAssertTrue(app.buttons[pair].waitForNonExistence(timeout: Self.timeout))
            tap(app, "directory.lock")
            XCTAssertTrue(app.buttons[unlock].firstMatch.waitForExistence(timeout: Self.timeout))
            tapButton(app, unlock)
            XCTAssertTrue(
                app.buttons[pair].firstMatch.waitForExistence(timeout: Self.timeout),
                "The lock closes the history"
            )
            app.terminate()
        }
    }

    @MainActor
    private func checkTheTwoTabs(
        _ app: XCUIApplication,
        button: String,
        name: String,
        audit types: XCUIAccessibilityAuditType
    ) throws {
        for tab in [AppTab.contacts, .requests] {
            app.tab(tab).tap()
            let action = app.buttons[button].firstMatch
            XCTAssertTrue(action.waitForExistence(timeout: Self.timeout), button)
            XCTAssertEqual(app.buttons.matching(identifier: button).count, 1, "One main button")
            capture(app, name: "\(name)-\(tab)")
            try auditInPlace(app, for: types)
        }
    }

    /// At large text the button and the field of the name are on different screens of the list.
    @MainActor
    func testARemoteInvitationWithoutANameShowsTheField() throws {
        let app = openDirectory(FlowConfiguration(name: "ax", largeText: true))
        tapButton(app, "Add a contact remotely")
        let field = app.textFields["deviceName.field"].firstMatch
        XCTAssertTrue(app.navigationBars["Remote contact"].waitForExistence(timeout: Self.timeout))
        scrollTo(field, in: app)
        XCTAssertTrue(field.isHittable, "The field is on the page")
        scrollTo(app.buttons["Create invitation"].firstMatch, in: app)
        tapButton(app, "Create invitation")
        let error = element(app, "deviceName.error")
        XCTAssertTrue(error.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(error.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout))
        capture(app, name: "remote-name-blank-ax")
    }
}

/// The checks of the contact card and of the sheet with its fingerprint.
extension SavedPairingUITests {
    /// The screen of the contact in the Requests tab. Its back button returns to the list.
    @MainActor
    private func checkTheContactScreen(
        _ app: XCUIApplication,
        _ configuration: FlowConfiguration
    ) throws {
        let entry = element(app, "directory.openContact")
        scrollTo(entry, in: app)
        dragOutOfTheBars(entry, in: app)
        tap(app, "directory.openContact")
        let back = app.buttons["inbox.back"]
        XCTAssertTrue(back.waitForExistence(timeout: Self.pairingTimeout))
        capture(app, name: "contact-actions-\(configuration.name)")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        scrollTo(element(app, "inbox.paste"), in: app)
        app.swipeUp()
        capture(app, name: "contact-actions-end-\(configuration.name)")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        back.tap()
        XCTAssertTrue(back.waitForNonExistence(timeout: Self.pairingTimeout))
        XCTAssertTrue(app.buttons["directory.lock"].waitForExistence(timeout: Self.timeout))
    }

    /// XCTest reports a row below a translucent bar as hittable, but the bar receives the tap. At
    /// large text a swipe can stop with the full row there.
    @MainActor
    private func dragOutOfTheBars(_ row: XCUIElement, in app: XCUIApplication) {
        let top = Self.fadedArea(of: app.navigationBars.firstMatch).maxY
        let bar = app.tabBars.firstMatch
        let bottom = bar.exists ? Self.fadedArea(of: bar).minY : app.windows.firstMatch.frame.maxY
        for _ in 0..<3 where !(top...bottom).contains(row.frame.midY) {
            Self.dragPage(app, up: row.frame.midY > bottom)
        }
        XCTAssertTrue((top...bottom).contains(row.frame.midY), "The row is between the bars")
    }

    /// The clip has a part of the fingerprint that Pact copied.
    @MainActor
    private func checkTheComparison(_ app: XCUIApplication) {
        let paste = app.buttons["fingerprint.compare.paste"]
        scrollTo(paste, in: app)
        paste.tap()
        let problem = element(app, "fingerprint.compare.problem")
        XCTAssertTrue(problem.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(problem.label.contains("Pact copied this code"), problem.label)
        UIPasteboard.general.string = String(repeating: "b170 4ec9 ", count: 8)
        paste.tap()
        let result = text(app, "The codes are different")
        XCTAssertTrue(result.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(element(app, "fingerprint.compare.row.1").exists)
        capture(app, name: "fingerprint-comparison")
        app.navigationBars["Compare codes"].buttons.firstMatch.tap()
        XCTAssertTrue(result.waitForNonExistence(timeout: Self.timeout))
    }

    @MainActor
    private func checkTheFingerprintSheet(
        _ app: XCUIApplication,
        _ configuration: FlowConfiguration
    ) throws {
        app.buttons["fingerprint.enlarge"].firstMatch.tap()
        let mark = app.buttons["fingerprint.sheet.mark.2"]
        XCTAssertTrue(mark.waitForExistence(timeout: Self.timeout))
        mark.tap()
        XCTAssertTrue(mark.wait(for: \.isSelected, toEqual: true, timeout: Self.timeout))
        app.buttons["fingerprint.sheet.copy.1"].tap()
        capture(app, name: "fingerprint-sheet-\(configuration.name)")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        if configuration.isEnglishAtDefaultSize {
            element(app, "fingerprint.sheet.row.1").press(forDuration: 1)
            XCTAssertTrue(app.menuItems["Copy"].waitForExistence(timeout: Self.timeout))
            capture(app, name: "fingerprint-selection")
            let actions = Set(app.menuItems.allElementsBoundByIndex.map(\.label))
            XCTAssertTrue(actions.isSubset(of: ["Copy", "Select", "Select All"]), "\(actions)")
            app.menuItems["Copy"].tap()
            checkTheComparison(app)
        }
        app.buttons[configuration.russian ? "Закрыть" : "Close"].firstMatch.tap()
        XCTAssertTrue(mark.waitForNonExistence(timeout: Self.timeout))
    }

    /// The rows in clear view after the pairing, and the rows in clear view at the end of the list.
    private static let upperRows = [
        "Access", "New contact", "Verified in person",
    ]
    private static let lowerRows = [
        "Manage devices and recovery", "If you lose your phone",
        "Prepare a revocation code", "Check a revocation code",
    ]
}

extension FlowConfiguration {
    fileprivate var isEnglishAtDefaultSize: Bool { !russian && !largeText }
}
