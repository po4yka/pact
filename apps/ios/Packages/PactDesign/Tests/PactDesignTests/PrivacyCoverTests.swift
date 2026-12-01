// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import PactDesign

/// The privacy cover of docs/ARCHITECTURE.md §13.8.
@Suite struct PrivacyCoverTests {
    @Test func anActiveSceneWithoutACaptureShowsTheContent() {
        #expect(PrivacyCover.reason(scenePhase: .active, capture: .notCaptured) == nil)
    }

    /// The app switcher shows an inactive scene, and the system takes its
    /// snapshot when the scene goes to the background. The system biometric
    /// prompt of Pact also makes the scene inactive: the cover then hides the
    /// content, and it cancels nothing (docs/ARCHITECTURE.md §13.4).
    @Test(arguments: [ScenePhase.inactive, ScenePhase.background])
    func aSceneThatIsNotActiveShowsTheCover(phase: ScenePhase) {
        #expect(PrivacyCover.reason(scenePhase: phase, capture: .notCaptured) == .sceneNotActive)
    }

    @Test(arguments: [ScenePhase.active, ScenePhase.inactive, ScenePhase.background])
    func aCaptureShowsTheCoverInEachPhase(phase: ScenePhase) {
        #expect(PrivacyCover.reason(scenePhase: phase, capture: .captured) == .capture)
    }

    @Test(arguments: [ScenePhase.active, ScenePhase.inactive, ScenePhase.background])
    func anUnknownCaptureStateShowsTheCoverInEachPhase(phase: ScenePhase) {
        #expect(
            PrivacyCover.reason(scenePhase: phase, capture: .unknown) == .captureStateUnknown
        )
    }

    @Test func theCaptureStatesOfUIKitMapToTheModel() {
        #expect(ScreenCapture(UISceneCaptureState.active) == .captured)
        #expect(ScreenCapture(UISceneCaptureState.inactive) == .notCaptured)
        #expect(ScreenCapture(UISceneCaptureState.unspecified) == .unknown)
    }

    @Test func aViewOutOfAWindowReportsAnUnknownState() {
        var reported: [ScreenCapture] = []
        let view = CaptureTraitView()
        view.onChange = { reported.append($0) }

        view.didMoveToWindow()

        #expect(reported == [.unknown])
    }

    // The tests of a view in a window need a window scene. They run inside
    // the application: PactTests/SceneCaptureObserverTests.swift.
}
