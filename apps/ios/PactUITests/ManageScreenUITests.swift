// SPDX-License-Identifier: MPL-2.0

import UIKit
import XCTest

/// The screen with the tools for the phones of the user and for a lost phone.
extension SavedPairingUITests {
    @MainActor
    func checkTheManageScreen(_ app: XCUIApplication, _ configuration: FlowConfiguration) throws {
        tap(app, "directory.manage")
        XCTAssertTrue(element(app, "manage.devices").waitForExistence(timeout: Self.timeout))
        capture(app, name: "manage-\(configuration.name)")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        app.navigationBars.buttons.element(boundBy: 0).tap()
    }

    @MainActor
    func checkTheRevocationScreen(
        _ app: XCUIApplication,
        _ configuration: FlowConfiguration
    ) throws {
        tap(app, "directory.revocation")
        XCTAssertTrue(element(app, "revocation.paste").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(element(app, "revocation.file").exists)
        capture(app, name: "revocation-check-\(configuration.name)")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(element(app, "directory.manage").waitForExistence(timeout: Self.timeout))
    }

    /// The core signs a real revocation of this phone. The fingerprint comes from the signed code.
    @MainActor
    func checkTheCodeScreen(_ app: XCUIApplication, _ configuration: FlowConfiguration) throws {
        let types: XCUIAccessibilityAuditType = [
            .contrast, .hitRegion, .sufficientElementDescription,
        ]
        tap(app, "directory.prepare")
        let create = element(app, "code.create")
        XCTAssertTrue(create.waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(element(app, "code.share").exists)
        capture(app, name: "revocation-code-create-\(configuration.name)")
        try auditInPlace(app, for: types)
        create.tap()
        let confirm = app.buttons[
            configuration.russian ? "Создать код отзыва" : "Create revocation"
        ]
        .firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: Self.timeout))
        confirm.tap()
        XCTAssertTrue(element(app, "code.print").waitForExistence(timeout: Self.pairingTimeout))
        XCTAssertFalse(create.exists)
        capture(app, name: "revocation-code-\(configuration.name)")
        try auditInPlace(app, for: types)
        for way in ["code.save", "code.share", "code.send", "code.nearby"] {
            let row = element(app, way)
            scrollTo(row, in: app)
            XCTAssertTrue(row.isHittable, way)
        }
        let enlarge = app.buttons["fingerprint.enlarge"].firstMatch
        scrollTo(enlarge, in: app)
        capture(app, name: "revocation-code-end-\(configuration.name)")
        try auditInPlace(app, for: types)
        enlarge.tap()
        let row = element(app, "fingerprint.sheet.row.1")
        XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
        app.buttons[configuration.russian ? "Закрыть" : "Close"].firstMatch.tap()
        XCTAssertTrue(row.waitForNonExistence(timeout: Self.timeout))
        app.navigationBars.buttons.element(boundBy: 0).tap()
        let entry = element(app, "directory.prepare")
        XCTAssertTrue(entry.waitForExistence(timeout: Self.timeout))
        entry.tap()
        XCTAssertTrue(
            element(app, "code.print").waitForExistence(timeout: Self.timeout),
            "The code stays until the lock"
        )
        app.navigationBars.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(entry.waitForExistence(timeout: Self.timeout))
    }

    /// The code is a real signed revocation of the other phone. The result is there only after the
    /// core saved the change.
    @MainActor
    func testARevocationCodeBlocksTheDeviceAfterTheConfirmation() throws {
        let configuration = FlowConfiguration(name: "en")
        let app = openDirectory(configuration, extra: ["-PactUITestRevocation"])
        pair(app, configuration)
        XCTAssertTrue(
            element(app, "directory.openContact").waitForExistence(timeout: Self.pairingTimeout)
        )
        scrollTo(element(app, "directory.revocation"), in: app)
        tap(app, "directory.revocation")
        tap(app, "revocation.paste")
        let block = element(app, "revocation.confirm.action")
        XCTAssertTrue(block.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts["Test iPhone"].exists)
        capture(app, name: "revocation-confirm")
        try auditInClearView(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        tap(app, "revocation.confirm.cancel")
        XCTAssertTrue(block.waitForNonExistence(timeout: Self.timeout))
        XCTAssertFalse(element(app, "revocation.done").exists, "Cancel does not block the device")
        tap(app, "revocation.paste")
        tap(app, "revocation.confirm.action")
        XCTAssertTrue(element(app, "revocation.done").waitForExistence(timeout: Self.timeout))
        XCTAssertFalse(element(app, "revocation.paste").exists)
        capture(app, name: "revocation-result")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        tap(app, "revocation.done")
        XCTAssertTrue(
            element(app, "directory.blocked").waitForExistence(timeout: Self.pairingTimeout)
        )
        XCTAssertFalse(element(app, "directory.openContact").exists)
    }

    /// The screen stays open with the error, because the list can hide its first row.
    @MainActor
    func testARevocationThatIsNotSavedShowsNoResult() {
        let configuration = FlowConfiguration(name: "en")
        let app = openDirectory(
            configuration,
            extra: ["-PactUITestRevocation", "-PactUITestRevocationFails"]
        )
        pair(app, configuration)
        XCTAssertTrue(
            element(app, "directory.openContact").waitForExistence(timeout: Self.pairingTimeout)
        )
        scrollTo(element(app, "directory.revocation"), in: app)
        tap(app, "directory.revocation")
        tap(app, "revocation.paste")
        tap(app, "revocation.confirm.action")
        XCTAssertTrue(
            element(app, "directory.failure").waitForExistence(timeout: Self.pairingTimeout)
        )
        XCTAssertTrue(element(app, "directory.failure").isHittable)
        XCTAssertTrue(element(app, "revocation.paste").exists)
        XCTAssertFalse(element(app, "revocation.done").exists)
        capture(app, name: "revocation-not-saved")
    }

    /// The system file picker is real. A canceled save shows no key.
    @MainActor
    func testTheRecoveryKeyShowsOnlyAfterTheFileIsSaved() throws {
        let configuration = FlowConfiguration(name: "en")
        let app = openDirectory(configuration)
        pair(app, configuration)
        tap(app, "directory.manage")
        tap(app, "manage.archive")
        let row = element(app, "archive.key.row.1")
        startArchive(app)
        let cancel = app.buttons["Cancel"].firstMatch
        XCTAssertTrue(cancel.waitForExistence(timeout: Self.pairingTimeout))
        XCTAssertFalse(row.exists)
        capture(app, name: "archive-save")
        cancel.tap()
        startArchive(app)
        XCTAssertFalse(row.exists, "A canceled save shows no key")
        let save = app.buttons["Save"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: Self.pairingTimeout))
        save.tap()
        let replace = app.buttons["Replace"].firstMatch
        if !row.waitForExistence(timeout: Self.timeout), replace.exists { replace.tap() }
        XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
        row.tap()
        XCTAssertTrue(row.isSelected)
        capture(app, name: "archive-key")
        try auditInPlace(app, for: [.contrast, .hitRegion, .sufficientElementDescription])
        app.navigationBars.buttons["Close"].firstMatch.tap()
        let stored = app.buttons.matching(identifier: "I stored the key")
        XCTAssertTrue(
            message(app, "Nobody can open the archive without this key, and")
                .waitForExistence(timeout: Self.timeout)
        )
        XCTAssertTrue(row.exists, "Close asks before the key goes away")
        stored.allElementsBoundByIndex.last?.tap()
        XCTAssertTrue(row.waitForNonExistence(timeout: Self.timeout))
        app.terminate()
        enterTheKeyOnANewPhone(configuration)
    }

    @MainActor
    private func enterTheKeyOnANewPhone(_ configuration: FlowConfiguration) {
        let app = openDirectory(configuration)
        tap(app, "directory.manage")
        tap(app, "manage.archive")
        let open = app.buttons["Open encrypted archive"].firstMatch
        XCTAssertTrue(open.waitForExistence(timeout: Self.pairingTimeout))
        open.tap()
        let file = app.cells.matching(NSPredicate(format: "label CONTAINS[c] 'pact'")).firstMatch
        XCTAssertTrue(file.waitForExistence(timeout: Self.pairingTimeout))
        file.tap()
        let rows = (1...4).map { app.secureTextFields["archive.key.entry.\($0)"].firstMatch }
        XCTAssertTrue(rows[0].waitForExistence(timeout: Self.pairingTimeout))
        XCTAssertEqual(rows.map(\.label), (1...4).map { "Row \($0)" })
        let restore = app.buttons["Restore data and create new identity"].firstMatch
        rows[0].tap()
        app.typeText(String(repeating: "9c41", count: 5))
        XCTAssertTrue(
            app.staticTexts["20 of 64 characters"].waitForExistence(timeout: Self.timeout)
        )
        XCTAssertFalse(app.buttons["Fill Strong Password"].exists)
        app.typeText("g")
        XCTAssertTrue(message(app, "Row 2, character 5").waitForExistence(timeout: Self.timeout))
        capture(app, name: "archive-key-error")
        UIPasteboard.general.string = String(repeating: "b170 4ec9 ", count: 8)
        rows[2].tap()
        rows[2].press(forDuration: 1.2)
        let paste = app.menuItems["Paste"].firstMatch
        XCTAssertTrue(paste.waitForExistence(timeout: Self.timeout))
        paste.tap()
        XCTAssertTrue(
            app.staticTexts["64 of 64 characters"].waitForExistence(timeout: Self.timeout)
        )
        XCTAssertEqual(app.staticTexts.matching(identifier: "16 of 16 characters").count, 4)
        XCTAssertFalse(rows.contains { ($0.value as? String ?? "").contains("b170") })
        scrollTo(restore, in: app)
        XCTAssertTrue(restore.isEnabled)
        capture(app, name: "archive-key-entry")
    }

    /// The system does not show the title of a confirmation that points to its button.
    @MainActor
    private func message(_ app: XCUIApplication, _ start: String) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch
    }

    @MainActor
    private func startArchive(_ app: XCUIApplication) {
        let create = app.buttons["Create encrypted archive"].firstMatch
        XCTAssertTrue(create.wait(for: \.isHittable, toEqual: true, timeout: Self.pairingTimeout))
        create.tap()
        XCTAssertTrue(
            message(app, "Anyone with the file and key")
                .waitForExistence(timeout: Self.timeout)
        )
        app.buttons.matching(identifier: "Create encrypted archive").allElementsBoundByIndex.last?
            .tap()
    }

    @MainActor
    func testEachToolForDevicesOpensFromTheManageScreen() throws {
        let configuration = FlowConfiguration(name: "en")
        let app = openDirectory(configuration)
        pair(app, configuration)
        tap(app, "directory.manage")
        openPushed(app, "manage.trust", "Trust history and permissions")
        openPushed(app, "manage.keys", "Change receive key")
        openPushed(app, "manage.introduction", "Introduce a linked phone") {
            XCTAssertFalse(app.buttons["Open introduction file"].exists)
            app.buttons.matching(NSPredicate(format: "label CONTAINS 'Test iPhone'"))
                .firstMatch.tap()
            XCTAssertTrue(
                app.buttons["Open introduction file"].waitForExistence(timeout: Self.timeout)
            )
            capture(app, name: "introduction-selected")
        }
        for (row, title) in [
            ("manage.devices", "Link my devices"), ("manage.circle", "Trust circle"),
            ("manage.archive", "Create encrypted archive"),
        ] {
            tap(app, row)
            let bar = app.navigationBars[title]
            XCTAssertTrue(bar.waitForExistence(timeout: Self.pairingTimeout), title)
            let close = bar.buttons["Close"]
            XCTAssertTrue(close.wait(for: \.isEnabled, toEqual: true, timeout: Self.timeout))
            close.tap()
            XCTAssertTrue(bar.waitForNonExistence(timeout: Self.timeout), title)
        }
        openPushed(app, "manage.recovered", "Recovered data") {
            XCTAssertTrue(
                app.staticTexts["No recovered data on this phone."]
                    .waitForExistence(timeout: Self.timeout)
            )
        }
        openPushed(app, "manage.notifications", "Notifications")
        tap(app, "directory.lock")
        XCTAssertTrue(
            app.navigationBars["Manage devices and recovery"].waitForNonExistence(
                timeout: Self.timeout
            )
        )
        XCTAssertTrue(
            app.buttons["Unlock contacts and requests"].firstMatch.waitForExistence(
                timeout: Self.timeout
            )
        )
    }

    /// Opens a row that can be below the visible part of the list, then goes back.
    @MainActor
    private func openPushed(
        _ app: XCUIApplication,
        _ row: String,
        _ title: String,
        check: () -> Void = {}
    ) {
        scrollTo(element(app, row), in: app)
        tap(app, row)
        let bar = app.navigationBars[title]
        XCTAssertTrue(bar.waitForExistence(timeout: Self.timeout), title)
        check()
        bar.buttons.element(boundBy: 0).tap()
        XCTAssertTrue(bar.waitForNonExistence(timeout: Self.timeout), title)
    }
}
