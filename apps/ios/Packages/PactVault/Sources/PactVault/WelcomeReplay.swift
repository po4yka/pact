// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// Settings can show the example without reading or changing the vault.
public struct WelcomeReplay: View {
    private let practice: (WelcomePractice) -> Void
    @State private var presented = false

    /// Passes the selected exercise to the app.
    public init(practice: @escaping (WelcomePractice) -> Void) {
        self.practice = practice
    }

    /// Shows the Settings button and opens the example in a full-screen view.
    public var body: some View {
        Button(vaultText("How Pact works")) {
            presented = true
        }
        .accessibilityIdentifier("settings.welcome")
        .fullScreenCover(isPresented: $presented) {
            ReplayScenes(practice: practice) { presented = false }
        }
    }
}

private struct ReplayScenes: View {
    let practice: (WelcomePractice) -> Void
    let close: () -> Void
    @State private var step = WelcomeStep.call
    @State private var progress = WelcomePlayback()

    var body: some View {
        Welcome(step: step, progress: progress, select: select, practice: practice, replay: true)
    }

    private func select(_ next: WelcomeStep?) {
        guard let next, next != .ready else {
            close()
            return
        }
        progress = WelcomePlayback(paused: progress.paused && next.sceneIndex != nil)
        step = next
    }
}
