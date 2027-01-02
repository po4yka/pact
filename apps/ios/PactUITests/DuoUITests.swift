// SPDX-License-Identifier: MPL-2.0

import XCTest

/// Run on a dedicated Duo simulator. Each test changes displays in the same session.
nonisolated final class DuoUITests: XCTestCase, RequestFlowTesting {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testFirstPairFitsTheOuterDisplayInLongTranslations() throws {
        let device = XCUIDevice.shared
        let hinge = try XCTUnwrap(device.hinge)
        hinge.angle = 0
        device.orientation = .portrait
        for language in ["fi", "hu", "id", "it", "ka", "ro", "ar"] {
            let app = XCUIApplication()
            app.launchArguments = [
                "-PactUITestFakeCore", "-PactUITestVault", "resume",
                "-AppleLanguages", "(\(language))",
                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
            ]
            app.launch()
            let tab = app.tab(.contacts)
            XCTAssertTrue(tab.waitForExistence(timeout: Self.timeout), language)
            tab.tap()
            let row = app.buttons["practice.row.1"]
            XCTAssertTrue(
                row.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout),
                language
            )
            XCTAssertTrue(app.windows.firstMatch.frame.contains(row.frame), language)
            capture(app, name: "outer-\(language)")
            app.terminate()
        }
    }

    @MainActor
    func testPaymentDraftSurvivesBothDisplaysAndRotation() throws {
        let device = XCUIDevice.shared
        let hinge = try XCTUnwrap(device.hinge)
        hinge.angle = 0
        device.orientation = .portrait
        let app = launch()
        let preview = app.buttons["requests.preview"]
        XCTAssertTrue(preview.waitForExistence(timeout: Self.timeout))
        preview.tap()
        let amount = app.textFields["Amount"]
        XCTAssertTrue(amount.waitForExistence(timeout: Self.timeout))
        amount.tap()
        amount.typeText("77.10")
        let closed = app.windows.firstMatch.frame.size
        for degrees in [130, 180, 90, 0] {
            hinge.angle = CGFloat(degrees) * .pi / 180
            if degrees == 90 { device.orientation = .landscapeLeft }
            if degrees == 0 { device.orientation = .portrait }
            XCTAssertTrue(amount.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout))
            XCTAssertEqual(amount.value as? String, "77.10")
            let size = app.windows.firstMatch.frame.size
            XCTAssertEqual(size == closed, degrees == 0)
            XCTAssertFalse(app.buttons["Sign the request"].exists)
            capture(app, name: "draft-\(degrees)")
        }
    }

    @MainActor
    func testClaimAndDecisionStayOnOneSideOfTheHinge() throws {
        let hinge = try XCTUnwrap(XCUIDevice.shared.hinge)
        hinge.angle = 0
        defer { hinge.angle = 0 }
        let app = launch(
            review: "claim",
            FlowConfiguration(name: "ru", russian: true, dark: true),
            extra: [
                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
            ]
        )
        hinge.angle = 130 * .pi / 180
        let list = app.collectionViews.firstMatch
        XCTAssertTrue(list.waitForExistence(timeout: Self.timeout))
        let account = text(app, "GE29 NB00")
        let approve = app.buttons["review.decision.approve"]
        for item in [account, approve, app.buttons["review.decision.decline"]] {
            for _ in 0..<12 where !item.isHittable { list.swipeUp() }
            XCTAssertTrue(item.isHittable)
            let frame = app.windows.firstMatch.frame
            let row = item.frame
            XCTAssertTrue(row.maxX <= frame.midX || row.minX >= frame.midX)
            capture(app, name: "review-\(item.identifier)")
        }
        for _ in 0..<6 where !approve.isHittable { list.swipeDown() }
        approve.tap()
        let cancel = app.buttons["confirm.cancel"]
        XCTAssertTrue(cancel.waitForExistence(timeout: Self.timeout))
        hinge.angle = 0
        XCTAssertTrue(app.navigationBars["Подтверждение"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(cancel.isHittable)
        cancel.tap()
        XCTAssertTrue(cancel.waitForNonExistence(timeout: Self.timeout))
        XCTAssertFalse(element(app, "flow.committed").exists)
    }

    @MainActor
    func testPairingCodeAndInstructionsUseDifferentPanels() throws {
        let device = XCUIDevice.shared
        let hinge = try XCTUnwrap(device.hinge)
        hinge.angle = 0
        defer {
            hinge.angle = 0
            device.orientation = .portrait
        }
        device.orientation = .portrait
        let app = launch(extra: ["-PactUITestTrial", "pairingNoCamera"])
        let pair = app.buttons["inbox.pair"]
        XCTAssertTrue(pair.waitForExistence(timeout: Self.timeout))
        pair.tap()
        typeDeviceName(app)
        app.buttons["pairing.start"].tap()
        let qr = element(app, "pairing.qr")
        let scan = app.buttons["pairing.show.scan"]
        XCTAssertTrue(qr.waitForExistence(timeout: Self.timeout))
        let portrait = app.windows.firstMatch.frame
        device.orientation = .landscapeLeft
        waitForRotation(app, from: portrait)
        let closed = app.windows.firstMatch.frame
        XCTAssertGreaterThan(closed.width, closed.height)
        XCTAssertTrue(closed.contains(qr.frame))
        XCTAssertTrue(scan.isHittable)
        hinge.angle = .pi
        for _ in 0..<50 where app.windows.firstMatch.frame.size == closed.size {
            _ = XCTWaiter.wait(for: [XCTestExpectation(description: "display")], timeout: 0.1)
        }
        XCTAssertNotEqual(app.windows.firstMatch.frame.size, closed.size)
        hinge.angle = .pi / 2
        checkRotations(app, qr: qr, scan: scan)
        XCTAssertTrue(qr.isHittable)
        scan.tap()
        XCTAssertTrue(element(app, "pairing.camera.denied").waitForExistence(timeout: Self.timeout))
        hinge.angle = .pi
        let settings = app.buttons["pairing.camera.settings"]
        XCTAssertTrue(settings.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout))
    }

    @MainActor
    private func waitForRotation(_ app: XCUIApplication, from frame: CGRect) {
        let rotated = CGSize(width: frame.height, height: frame.width)
        XCTAssertTrue(
            app.windows.firstMatch.wait(for: \.frame.size, toEqual: rotated, timeout: Self.timeout)
        )
    }

    @MainActor
    private func checkRotations(_ app: XCUIApplication, qr: XCUIElement, scan: XCUIElement) {
        let device = XCUIDevice.shared
        var previous = CGRect.zero
        for orientation in [
            UIDeviceOrientation.landscapeLeft, .portrait, .landscapeRight, .portraitUpsideDown,
        ] {
            device.orientation = orientation
            if !previous.isEmpty { waitForRotation(app, from: previous) }
            XCTAssertTrue(scan.wait(for: \.isHittable, toEqual: true, timeout: Self.timeout))
            let window = app.windows.firstMatch.frame
            let wide = window.width > window.height
            if !previous.isEmpty { XCTAssertNotEqual(wide, previous.width > previous.height) }
            previous = window
            XCTAssertTrue(window.contains(qr.frame))
            XCTAssertTrue(window.contains(scan.frame))
            if wide {
                XCTAssertLessThanOrEqual(qr.frame.maxX, window.midX)
                XCTAssertGreaterThanOrEqual(scan.frame.minX, window.midX)
            } else {
                XCTAssertLessThanOrEqual(qr.frame.maxY, window.midY)
                XCTAssertGreaterThanOrEqual(scan.frame.minY, window.midY)
            }
            capture(app, name: "pairing-\(orientation.rawValue)")
        }
    }
}
