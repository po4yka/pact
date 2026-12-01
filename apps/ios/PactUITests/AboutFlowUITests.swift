// SPDX-License-Identifier: MPL-2.0

import XCTest

/// UI tests of the About flow. Each test launches the application with the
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
        ("Pact-Sign-1", "Signatures of signed objects"),
        ("Pact-Seal-1", "Encryption of capsules"),
        ("Pact-Vault-1", "Encryption of local storage"),
    ]
    /// The largest count of VoiceOver steps from the top of the About screen
    /// to the last profile row. The screen has fewer elements.
    private static let voiceOverStepLimit = 20
    /// The time that VoiceOver can use after `enable()` to accept the first
    /// move.
    private static let voiceOverStartTimeout: TimeInterval = 20

    @MainActor
    func testTheAboutScreenOpensAProfileAndReturns() {
        let app = launchWithFakeCore()

        profileRow("Pact-Seal-1", in: app).tap()

        XCTAssertTrue(app.navigationBars["Pact-Seal-1"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts["Purpose, Encryption of capsules"].exists)
        XCTAssertTrue(app.staticTexts["Status, Candidate"].exists)

        app.navigationBars["Pact-Seal-1"].buttons.firstMatch.tap()

        XCTAssertTrue(app.navigationBars["About Pact"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts[Self.versionLabel].exists)
    }

    @MainActor
    func testTheAboutAndProfileScreensPassTheAccessibilityAudit() throws {
        let app = launchWithFakeCore()
        try app.performAccessibilityAudit { issue in Self.isAcceptedAuditIssue(issue) }

        profileRow("Pact-Sign-1", in: app).tap()
        XCTAssertTrue(app.navigationBars["Pact-Sign-1"].waitForExistence(timeout: Self.timeout))
        try app.performAccessibilityAudit { issue in Self.isAcceptedAuditIssue(issue) }
    }

    @MainActor
    func testVoiceOverReadsTheVersionAndEachProfileRow() throws {
        _ = launchWithFakeCore()
        let voiceOver = XCUIDevice.shared.voiceOverService
        addTeardownBlock { @MainActor in
            Self.turnOffVoiceOver()
        }
        try voiceOver.enable()

        // The element that has the focus first is read before the first move.
        var utterances = [(try? voiceOver.currentSpeech())?.utterance].compactMap { $0 }
        utterances.append(try Self.firstMoveForward(voiceOver))
        while utterances.count < Self.voiceOverStepLimit,
            !(utterances.last ?? "").contains("Pact-Vault-1")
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
                        && utterance.contains("Candidate")
                        && utterance.localizedCaseInsensitiveContains("button")
                },
                "VoiceOver did not read the row of \(identifier) as one button: \(utterances)"
            )
        }
    }

    /// The label of the footer of the profile list on the About screen.
    private static let profileFooterLabel = """
        Each profile is a candidate. Its format is not final, and this version of Pact does \
        no cryptographic operation with it.
        """

    /// Tells if the audit issue `issue` is accepted. Each other issue fails
    /// the audit.
    ///
    /// 1. A contrast issue with the description "Contrast nearly passed". The
    ///    audit gives it for the section headers and footers of a list. They
    ///    use the secondary label color of the system on the grouped
    ///    background of the system, as docs/PLATFORM-STACK.md §4.4 requires,
    ///    and the application sets no color of its own. A contrast issue that
    ///    did not nearly pass fails the audit.
    /// 2. The audit reports that the footer of the profile list does not support
    ///    Dynamic Type. The footer does change its size: the snapshot
    ///    `largeText` of `PactAbout` shows it, and a change of the text size
    ///    while the application runs makes the footer larger (checked on
    ///    1 December 2026 with the iOS 27.0 simulator). The probable cause is
    ///    that the footer is the last element of the list and goes below the
    ///    visible area at the largest text sizes. The match uses the full label,
    ///    so a change of the footer makes the audit fail again.
    @MainActor
    private static func isAcceptedAuditIssue(_ issue: XCUIAccessibilityAuditIssue) -> Bool {
        switch issue.auditType {
        case .contrast:
            issue.compactDescription == "Contrast nearly passed"
        case .dynamicType:
            issue.element?.label == profileFooterLabel
        default:
            false
        }
    }

    /// Launches the application with the fake core and waits for the About
    /// screen with the data of the fake core.
    @MainActor
    private func launchWithFakeCore() -> XCUIApplication {
        continueAfterFailure = false
        // An interrupted earlier run can leave VoiceOver on in the simulator.
        Self.turnOffVoiceOver()
        let app = XCUIApplication()
        app.launchArguments = [Self.fakeCoreArgument]
        app.launch()
        XCTAssertTrue(app.navigationBars["About Pact"].waitForExistence(timeout: Self.timeout))
        XCTAssertTrue(app.staticTexts[Self.versionLabel].waitForExistence(timeout: Self.timeout))
        return app
    }

    /// Moves the VoiceOver focus to the next element for the first time and
    /// returns the speech.
    ///
    /// In CI, VoiceOver refused the first move after `enable()` with the
    /// error "Failed to send moveForward command". This function tries the
    /// first move again until ``voiceOverStartTimeout`` ends. Each later move
    /// must succeed on the first attempt.
    @MainActor
    private static func firstMoveForward(_ voiceOver: XCUIVoiceOverService) throws -> String {
        let deadline = Date.now.addingTimeInterval(voiceOverStartTimeout)
        while true {
            do {
                return try voiceOver.moveForward().utterance
            } catch  where Date.now < deadline {
                Thread.sleep(forTimeInterval: 1)
            }
        }
    }

    /// Turns off VoiceOver if it is on.
    @MainActor
    private static func turnOffVoiceOver() {
        let voiceOver = XCUIDevice.shared.voiceOverService
        if voiceOver.isEnabled {
            _ = try? voiceOver.disable()
        }
    }

    /// The button of the profile `identifier` on the About screen. VoiceOver
    /// reads the label of the row with the identifier first.
    @MainActor
    private func profileRow(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", identifier))
            .firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: Self.timeout))
        return row
    }
}
