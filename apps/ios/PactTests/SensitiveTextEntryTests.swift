// SPDX-License-Identifier: MPL-2.0

import Observation
import PactDesign
import SwiftUI
import Testing
import UIKit

/// The sensitive text field of docs/ARCHITECTURE.md §13.8 in a real window
/// scene. These tests run inside the application, because a window needs a
/// window scene. They check the UIKit text field that SwiftUI makes. Each
/// test makes its window the key window and moves the first responder, so the
/// tests run one after the other.
@MainActor
@Suite(.serialized) struct SensitiveTextEntryTests {
    @Test func theFieldHasNoAutocorrectionNoSpellCheckingAndNoWritingTools() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.textField()

        #expect(field.autocorrectionType == .no)
        // The default spell checking follows autocorrection.
        #expect(field.spellCheckingType == .default || field.spellCheckingType == .no)
        #expect(field.writingToolsBehavior == .none)
    }

    @Test func aCaptureRemovesTheFocusAndDisablesTheField() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()

        host.setCapture(.active)
        try await host.waitUntil { !field.isFirstResponder && !field.isEnabled }

        host.setCapture(.inactive)
        try await host.waitUntil { field.isEnabled }
        // The field does not get the focus again without the user.
        #expect(!field.isFirstResponder)
    }

    @Test func anUnknownCaptureStateRemovesTheFocusAndDisablesTheField() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()

        host.setCapture(.unspecified)
        try await host.waitUntil { !field.isFirstResponder && !field.isEnabled }
    }

    /// The app switcher shows an inactive scene. The system biometric prompt
    /// also makes the scene inactive.
    @Test(arguments: [ScenePhase.inactive, ScenePhase.background])
    func aSceneThatIsNotActiveRemovesTheFocusAndDisablesTheField(phase: ScenePhase) async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()

        host.conditions.phase = phase
        try await host.waitUntil { !field.isFirstResponder && !field.isEnabled }

        host.conditions.phase = .active
        try await host.waitUntil { field.isEnabled }
        #expect(!field.isFirstResponder)
    }
}

/// The scene phase of the test screen. A hosting controller outside a SwiftUI
/// scene gets no scene phase from the system, so the test sets it.
@MainActor
@Observable
private final class Conditions {
    var phase = ScenePhase.active
}

private struct FieldScreen: View {
    let conditions: Conditions
    @State private var text = "500.00"

    var body: some View {
        TextField("Amount", text: $text)
            .sensitiveTextEntry()
            .environment(\.scenePhase, conditions.phase)
    }
}

/// A key window with one sensitive text field.
@MainActor
private struct FieldHost {
    let window: UIWindow
    let conditions = Conditions()

    init() throws {
        let scene = try #require(
            UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }.first
        )
        window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(
            rootView: FieldScreen(conditions: conditions)
        )
        window.makeKeyAndVisible()
    }

    func close() {
        window.endEditing(true)
        window.isHidden = true
    }

    func setCapture(_ state: UISceneCaptureState) {
        window.traitOverrides.sceneCaptureState = state
        window.layoutIfNeeded()
    }

    func textField() async throws -> UITextField {
        var field: UITextField?
        try await waitUntil {
            field = Self.firstTextField(in: window)
            return field != nil
        }
        return try #require(field)
    }

    /// Returns the text field after the observer reported a known capture
    /// state and the field became the first responder.
    func focusedTextField() async throws -> UITextField {
        let field = try await textField()
        try await waitUntil { field.isEnabled }
        #expect(field.becomeFirstResponder())
        return field
    }

    /// Waits at most five seconds for the condition.
    func waitUntil(_ condition: () -> Bool) async throws {
        for _ in 0..<500 where !condition() {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(10))
        }
        #expect(condition())
    }

    private static func firstTextField(in view: UIView) -> UITextField? {
        if let field = view as? UITextField {
            return field
        }
        for subview in view.subviews {
            if let field = firstTextField(in: subview) {
                return field
            }
        }
        return nil
    }
}
