// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

extension View {
    /// Configures a text field for sensitive data
    /// (docs/ARCHITECTURE.md §13.8).
    ///
    /// The keyboard runs in a process of the system, outside the views of
    /// Pact, so the privacy cover cannot hide it. Thus the field removes its
    /// focus, and the system dismisses the keyboard, under the conditions of
    /// the privacy cover: the scene is not active, or the capture state is
    /// captured or unknown. Under these conditions the field is also
    /// disabled, so it cannot get the focus again. The modifier does not give
    /// the focus back after the conditions end.
    ///
    /// The field also turns off autocorrection (and with it the default spell
    /// checking) and Writing Tools.
    ///
    /// Apply it to each `TextField`, `TextEditor`, and `SecureField` of Pact.
    /// The modifier adds its own focus binding. A focus binding of the caller
    /// on the same field stays valid: it reports the focus, and it can set
    /// the focus while no condition is true.
    public func sensitiveTextEntry() -> some View {
        modifier(SensitiveTextEntryModifier())
    }
}

private struct SensitiveTextEntryModifier: ViewModifier {
    @Environment(\.scenePhase) private var scenePhase
    @State private var capture = ScreenCapture.unknown
    @FocusState private var isFocused: Bool

    func body(content: Content) -> some View {
        // The same conditions as the privacy cover. Before the observer
        // reports, the capture state is unknown: the field is disabled.
        let isBlocked = PrivacyCover.reason(scenePhase: scenePhase, capture: capture) != nil
        content
            .autocorrectionDisabled()
            .writingToolsBehavior(.disabled)
            .focused($isFocused)
            .disabled(isBlocked)
            .onChange(of: isBlocked, initial: true) { _, isBlocked in
                if isBlocked {
                    isFocused = false
                }
            }
            .background {
                SceneCaptureObserver { capture = $0 }
                    .accessibilityHidden(true)
            }
    }
}
