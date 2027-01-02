// SPDX-License-Identifier: MPL-2.0

import XCTest

/// The vault test uses the normal application. The About tests use the
/// fake core of the UI tests (`UITestFakeCore` in the application target), so
/// the result does not depend on the version of the Rust core. Only a debug
/// build has the fake core.
///
/// `XCTestCase` has nonisolated initializers, so the class is `nonisolated`,
/// and each method that uses XCUITest runs on the main actor.
nonisolated final class AboutFlowUITests: XCTestCase {
    /// The text of `UITestFakeCore.launchArgument` in the application target.
    private static let fakeCoreArgument = "-PactUITestFakeCore"
    /// The text of `UITestFakeCore.version` in the application target.
    private static let fakeCoreVersion = "0.0.0-ui-test"
    /// The accessibility label of the version row. `LabeledContent` in a list
    /// gives one label with the title and the value.
    private static let versionLabel = "Version of the Rust core, \(fakeCoreVersion)"
    /// The time that the application can use to show a screen.
    private static let timeout: TimeInterval = 10
    /// The profiles of the fake core and the label of each purpose.
    private static let profiles = [
        ("Pact-Sign-1", "Digital signatures"),
        ("Pact-Seal-2", "Encryption of capsules"),
        ("Pact-Vault-1", "Vault encryption"),
    ]
    /// The largest count of VoiceOver steps from the top of the About screen
    /// to the version after the last profile. The screen has fewer elements.
    private static let voiceOverStepLimit = 20

    @MainActor
    func testTheVaultIsReachableFromANormalLaunch() throws {
        let app = XCUIApplication()
        app.launch()
        openVaultIfNeeded(app)
        let tab = app.tabBars.buttons["Vault"]
        XCTAssertTrue(tab.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(tab.isSelected)
        XCTAssertTrue(app.navigationBars["Vault"].waitForExistence(timeout: Self.timeout))
        let action = app.buttons.matching(
            NSPredicate(
                format: "label IN %@",
                [
                    "Create vault", "Continue setup", "Unlock vault", "Check again",
                ]
            )
        )
        XCTAssertTrue(action.firstMatch.waitForExistence(timeout: Self.timeout))
        XCTAssertEqual(action.count, 1)
        let title = action.firstMatch.label
        XCTAssertTrue(action.firstMatch.isEnabled)
        let signing = app.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "protected hardware for keys")
        )
        let support = app.buttons.matching(
            NSPredicate(format: "label CONTAINS %@", "Device support")
        ).firstMatch
        XCTAssertTrue(support.waitForExistence(timeout: Self.timeout))
        if !signing.firstMatch.exists { support.tap() }
        XCTAssertTrue(signing.firstMatch.waitForExistence(timeout: Self.timeout))
        try Self.audit(app, for: .all) { _ in false }
        if title == "Check again" {
            XCTAssertTrue(
                app.staticTexts.matching(
                    NSPredicate(format: "label CONTAINS %@", "Pact cannot access the vault")
                ).firstMatch.exists
            )
            action.firstMatch.tap()
            XCTAssertTrue(app.buttons[title].waitForExistence(timeout: Self.timeout))
            XCTAssertFalse(app.buttons["Create vault"].exists)
        }
        XCTAssertFalse(app.buttons["Rotate encryption key"].exists)
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.navigationBars["Settings"].waitForExistence(timeout: Self.timeout))
        tab.tap()
        XCTAssertTrue(app.buttons[title].waitForExistence(timeout: Self.timeout))
    }

    @MainActor
    func testDiagnosticsPreviewNeedsNoOpenVault() {
        let app = XCUIApplication()
        app.launch()
        openVaultIfNeeded(app)
        app.tabBars.buttons["Settings"].tap()
        let diagnostics = app.buttons["Diagnostics"]
        XCTAssertTrue(diagnostics.waitForExistence(timeout: Self.timeout))
        diagnostics.tap()
        XCTAssertTrue(app.navigationBars["Diagnostics"].waitForExistence(timeout: Self.timeout))
        let preview = app.staticTexts.matching(
            NSPredicate(format: "label CONTAINS %@", "Public exchange: off")
        ).firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(preview.label.contains("Pact iOS"))
        XCTAssertTrue(preview.label.contains("Pact-Vault-1"))
        let share = app.buttons["settings.report"]
        for _ in 0..<3 where !share.isHittable { app.swipeUp() }
        XCTAssertTrue(share.isHittable)
        XCTAssertFalse(app.buttons["Unlock vault"].exists)
    }

    @MainActor
    func testTheDiscKeepsItsPlaceDuringInteraction() {
        let app = launchWithFakeCore()
        let disc = app.buttons["Split Pact seal"]
        XCTAssertTrue(disc.waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(disc.isHittable)
        let title = app.staticTexts["Cryptographic profiles"]
        let originalTitle = title.frame
        let originalDisc = disc.frame
        disc.tap()
        XCTAssertEqual(title.frame, originalTitle)
        let start = disc.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        let end = disc.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5))
        start.press(forDuration: 0.1, thenDragTo: end)
        assertPlace(disc.frame, originalDisc)
        assertPlace(title.frame, originalTitle)
        XCTAssertTrue(app.navigationBars["About Pact"].exists)
    }

    /// The press response of the seal is a spring. In a slow run, for example with the Address
    /// Sanitizer, the spring can be less than 0.01 pt from rest when the test reads the frame. A
    /// change of layout moves a frame by much more than the 0.5 pt tolerance.
    private func assertPlace(
        _ frame: CGRect,
        _ expected: CGRect,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        for (value, target) in [
            (frame.minX, expected.minX), (frame.minY, expected.minY),
            (frame.width, expected.width), (frame.height, expected.height),
        ] {
            XCTAssertEqual(value, target, accuracy: 0.5, file: file, line: line)
        }
    }

    @MainActor
    func testTheAboutScreenOpensAProfileAndReturns() {
        let app = launchWithFakeCore()

        profileRow("Pact-Seal-2", in: app).tap()

        XCTAssertTrue(app.navigationBars["Pact-Seal-2"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts["Encryption of capsules"].exists)
        XCTAssertTrue(app.staticTexts["Not used in this version"].exists)
        XCTAssertTrue(app.staticTexts["Candidate"].exists)

        app.navigationBars["Pact-Seal-2"].buttons.firstMatch.tap()

        XCTAssertTrue(app.navigationBars["About Pact"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts[Self.versionLabel].exists)
    }

    @MainActor
    func testTheAboutAndProfileScreensPassTheAccessibilityAudit() throws {
        let app = launchWithFakeCore()
        let version = app.staticTexts[Self.versionLabel]
        let done = app.buttons["Done"]
        XCTAssertTrue(done.waitForExistence(timeout: Self.timeout))
        XCTAssertLessThanOrEqual(version.frame.maxY, done.frame.minY)
        try Self.audit(app, for: .all) { _ in false }

        profileRow("Pact-Sign-1", in: app).tap()
        XCTAssertTrue(app.navigationBars["Pact-Sign-1"].waitForExistence(timeout: Self.timeout))
        try Self.audit(app, for: .all) { _ in false }
    }

    @available(iOS 27.0, *)
    @MainActor
    func testVoiceOverReadsTheVersionAndEachProfileRow() throws {
        _ = launchWithFakeCore()
        let voiceOver = XCUIDevice.shared.voiceOverService
        addTeardownBlock { @MainActor in
            Self.turnOffVoiceOver()
        }
        try voiceOver.enable()

        var utterances = [(try? voiceOver.currentSpeech())?.utterance].compactMap { $0 }
        while utterances.count < Self.voiceOverStepLimit,
            !(utterances.last ?? "").contains(Self.fakeCoreVersion)
        {
            utterances.append(try voiceOver.moveForward().utterance)
        }

        XCTAssertTrue(
            utterances.contains { $0.contains(Self.fakeCoreVersion) },
            "VoiceOver did not read the version: \(utterances)"
        )
        for (identifier, purpose) in Self.profiles {
            XCTAssertTrue(
                utterances.contains { utterance in
                    utterance.contains(identifier) && utterance.contains(purpose)
                        && utterance.contains(
                            identifier == "Pact-Vault-1"
                                ? "Used here" : "Not used here"
                        )
                        && utterance.localizedCaseInsensitiveContains("button")
                },
                "VoiceOver did not read the row of \(identifier) as one button: \(utterances)"
            )
        }
    }

    /// Launches the application with the fake core and waits for the About
    /// screen with the data of the fake core.
    @MainActor
    private func launchWithFakeCore() -> XCUIApplication {
        continueAfterFailure = false
        Self.turnOffVoiceOver()
        let app = XCUIApplication()
        app.launchArguments = [Self.fakeCoreArgument]
        app.launch()
        openVaultIfNeeded(app)
        let about = app.tabBars.buttons["Settings"]
        XCTAssertTrue(about.waitForExistence(timeout: Self.timeout))
        about.tap()
        app.buttons["About Pact"].tap()
        XCTAssertTrue(app.navigationBars["About Pact"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts[Self.versionLabel].waitForExistence(timeout: Self.timeout))
        return app
    }

    /// Turns off VoiceOver if it is on.
    @MainActor
    private static func turnOffVoiceOver() {
        guard #available(iOS 27.0, *) else { return }
        let voiceOver = XCUIDevice.shared.voiceOverService
        if voiceOver.isEnabled {
            _ = try? voiceOver.disable()
        }
    }

    /// The button of the profile `identifier` on the About screen. VoiceOver
    /// reads the purpose and usage before the identifier.
    @MainActor
    private func profileRow(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", identifier))
            .firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
        return row
    }
}
