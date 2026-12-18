// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The pairing of the trial path (ADR-038) with the scenarios `pairing` and
/// `pairingNoCamera` of `UITestTrial`: a second trial engine in the process
/// plays the other phone. The simulator has no camera, so the scanner slot
/// gives the QR texts of the peer, and the peer reads the QR texts of this
/// phone; both go through the QR codec of the core. The QR image and the
/// live camera are not in this test. Each step gets the accessibility audit
/// in English, in Russian, in the dark appearance and at large text, with
/// the exclusions of `auditInClearView` and the measured exclusion of
/// `TrialInboxUITests.isMeasuredClippedReport`.
nonisolated final class TrialPairingUITests: XCTestCase, RequestFlowTesting {
    override func setUp() async throws {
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
        XCTAssertTrue(target.waitForExistence(timeout: timeout), identifier)
        scrollTo(target, in: app)
        XCTAssertTrue(target.wait(for: \.isEnabled, toEqual: true, timeout: timeout), identifier)
        target.tap()
    }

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
        capture(app, name: "pairing-\(step)-\(configuration.name)")
        try auditInClearView(app) { issue in
            TrialInboxUITests.isMeasuredClippedReport(
                issue,
                app: app,
                configuration: configuration
            )
        }
    }

    /// Both exchanges, both comparisons, the decision and the wait, then
    /// the inbox has the contact. Each step gets the audit.
    @MainActor
    func testTheFullPairingWithTheInProcessPeer() throws {
        for configuration in Self.configurations {
            let app = launch("pairing", configuration)
            try audit(app, "inbox", configuration, still: "inbox.pair")
            tap(app, "inbox.pair")
            try audit(app, "start", configuration, still: "pairing.start")
            tap(app, "pairing.start")
            for exchange in 1...2 {
                try audit(app, "show-\(exchange)", configuration, still: "pairing.show.scan")
                XCTAssertTrue(element(app, "pairing.code").exists)
                tap(app, "pairing.show.scan")
                tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
                let row = element(app, "pairing.row.1")
                XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
                XCTAssertFalse(row.isSelected)
                row.tap()
                XCTAssertTrue(row.wait(for: \.isSelected, toEqual: true, timeout: Self.timeout))
                try audit(app, "compare-\(exchange)", configuration, still: "pairing.title")
                tap(app, "pairing.compare.match")
            }
            try audit(app, "confirm", configuration, still: "pairing.confirm.action")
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
            tap(app, "pairing.start")
            tap(app, "pairing.show.scan")
            tap(app, "pairing.show.done", timeout: Self.pairingTimeout)
            tap(app, "pairing.compare.mismatch")
            try audit(app, "stopped", configuration, still: "pairing.stopped.again")
            if !configuration.russian {
                XCTAssertTrue(
                    element(app, "pairing.stopped.text").label.hasPrefix(
                        "The codes are different. Nothing was saved."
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
        tap(app, "pairing.start")
        tap(app, "pairing.show.scan")
        let show = element(app, "pairing.scan.showCode")
        XCTAssertTrue(show.waitForExistence(timeout: Self.timeout))
        XCTAssertEqual(show.label, "Show my code")
        show.tap()
        XCTAssertTrue(element(app, "pairing.show.scan").waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(element(app, "pairing.code").exists)
    }

    /// Without the camera, the scan step says why, and offers the settings.
    @MainActor
    func testTheScanWithoutTheCameraOffersTheSettings() throws {
        for configuration in Self.configurations {
            let app = launch("pairingNoCamera", configuration)
            tap(app, "inbox.pair")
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
