// SPDX-License-Identifier: MPL-2.0

import Testing
import UIKit

@testable import PactDesign

/// The observer of the capture state trait in a real window scene
/// (docs/ARCHITECTURE.md §13.8). These tests run inside the application,
/// because a window needs a window scene.
@MainActor
@Suite struct SceneCaptureObserverTests {
    @Test(arguments: [
        (UISceneCaptureState.active, ScreenCapture.captured),
        (UISceneCaptureState.inactive, ScreenCapture.notCaptured),
    ])
    func aViewInAWindowReportsEachChangeOfTheTraitOfTheWindow(
        state: UISceneCaptureState,
        expected: ScreenCapture
    ) throws {
        let scene = try #require(
            UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }.first
        )
        let window = UIWindow(windowScene: scene)
        var reported: [ScreenCapture] = []
        let view = CaptureTraitView()
        view.onChange = { reported.append($0) }

        window.addSubview(view)
        // The first value comes from the window scene. It is known.
        #expect(reported.first.map { $0 != .unknown } == true)

        window.traitOverrides.sceneCaptureState = state
        view.updateTraitsIfNeeded()

        #expect(reported.last == expected)
    }
}
