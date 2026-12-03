// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// What the system reports about a capture of the scene: a screen
/// recording, a mirroring, or AirPlay (docs/ARCHITECTURE.md §13.8).
public nonisolated enum ScreenCapture: Sendable, Equatable {
    /// The system reports no capture.
    case notCaptured
    /// The system reports a capture.
    case captured
    /// The system did not report a value, or it reported a value that this
    /// version of Pact does not know.
    case unknown
}

/// The reason why the privacy cover hides the content.
public nonisolated enum PrivacyCoverReason: Sendable, Equatable {
    /// The scene is not active, for example in the app switcher.
    case sceneNotActive
    /// The system reports a capture of the scene.
    case capture
    /// The capture state is unknown, for example before the view is in a
    /// window. The decision fails closed.
    case captureStateUnknown
}

/// The decision about the privacy cover of docs/ARCHITECTURE.md §13.8.
///
/// The cover only hides the content. It is not a cancel of an operation:
/// the scene is also inactive during the system biometric prompt of Pact
/// itself (docs/ARCHITECTURE.md §13.4). The content below the cover keeps
/// its state.
public enum PrivacyCover {
    /// Returns the reason to show the cover, or `nil` when the content is
    /// visible.
    ///
    /// The content is visible only in an active scene without a capture.
    /// An unknown capture state shows the cover: the decision fails closed.
    public nonisolated static func reason(
        scenePhase: ScenePhase,
        capture: ScreenCapture
    ) -> PrivacyCoverReason? {
        switch capture {
        case .captured: .capture
        case .unknown: .captureStateUnknown
        case .notCaptured: scenePhase == .active ? nil : .sceneNotActive
        }
    }
}

extension View {
    /// Hides the content behind an opaque cover when the scene is not active
    /// or when the system reports a capture of the scene
    /// (docs/ARCHITECTURE.md §13.8).
    ///
    /// Apply it once, to the root view of a scene. The cover uses the
    /// background style of the environment, so no ancestor sets a
    /// translucent `backgroundStyle`. The cover does not hide a presented
    /// view or the keyboard: a sheet with sensitive data has its own cover,
    /// and each text field uses `sensitiveTextEntry()`.
    public func privacyCover() -> some View {
        modifier(PrivacyCoverModifier())
    }
}

private struct PrivacyCoverModifier: ViewModifier {
    @Environment(\.scenePhase) private var scenePhase
    @State private var capture = ScreenCapture.unknown

    func body(content: Content) -> some View {
        let reason = PrivacyCover.reason(scenePhase: scenePhase, capture: capture)
        content
            // The content stays in the hierarchy and keeps its state. The
            // cover takes the touches, and VoiceOver reads the cover only.
            .accessibilityHidden(reason != nil)
            .overlay {
                if let reason {
                    PrivacyCoverView(reason: reason)
                }
            }
            .background {
                SceneCaptureObserver { capture = $0 }
                    .accessibilityHidden(true)
            }
    }
}

/// The opaque view that the privacy cover shows.
struct PrivacyCoverView: View {
    let reason: PrivacyCoverReason

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "lock.fill")
                .font(.largeTitle)
                .accessibilityHidden(true)
            Text(reason.message)
                .font(.body)
                .multilineTextAlignment(.center)
        }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(.background)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

extension PrivacyCoverReason {
    var message: LocalizedStringKey {
        switch self {
        // An unknown state does not mean a capture, so the cover does not
        // say that the screen is recorded.
        case .sceneNotActive, .captureStateUnknown:
            "Pact"
        case .capture:
            """
            Pact hides its content while the screen is recorded, mirrored, or shared.
            """
        }
    }
}
