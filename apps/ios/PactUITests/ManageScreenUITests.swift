// SPDX-License-Identifier: MPL-2.0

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
    func testEachToolForDevicesOpensFromTheManageScreen() throws {
        let configuration = FlowConfiguration(name: "en")
        let app = openDirectory(configuration)
        pair(app, configuration)
        tap(app, "directory.manage")
        for (row, title) in [
            ("manage.trust", "Trust history and permissions"), ("manage.keys", "Receive keys"),
            ("manage.introduction", "Introduce a linked phone"),
            ("manage.notifications", "Notifications"), ("manage.recovered", "Recovered data"),
        ] {
            tap(app, row)
            let bar = app.navigationBars[title]
            XCTAssertTrue(bar.waitForExistence(timeout: Self.timeout), title)
            if row == "manage.introduction" {
                XCTAssertFalse(app.buttons["Open introduction file"].exists)
                app.buttons.matching(NSPredicate(format: "label CONTAINS 'Test iPhone'"))
                    .firstMatch.tap()
                XCTAssertTrue(
                    app.buttons["Open introduction file"].waitForExistence(timeout: Self.timeout)
                )
                capture(app, name: "introduction-selected")
            }
            bar.buttons.element(boundBy: 0).tap()
            XCTAssertTrue(bar.waitForNonExistence(timeout: Self.timeout), title)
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
}
