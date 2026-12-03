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
///
/// The field of each test also has a focus binding of the caller, as a screen
/// of Pact can have.
@MainActor
@Suite(.serialized) struct SensitiveTextEntryTests {
    @Test func theFieldHasNoAutocorrectionAndNoWritingTools() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.textField()

        // The default spell checking is off when autocorrection is off.
        #expect(field.autocorrectionType == .no)
        #expect(field.writingToolsBehavior == .none)
    }

    @Test func aCaptureRemovesTheFocusAndDisablesTheField() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()

        host.setCapture(.active)
        try await host.waitUntil {
            !field.isFirstResponder && !field.isEnabled && !host.conditions.callerFocus
        }

        host.setCapture(.inactive)
        try await host.waitUntil { field.isEnabled }
        // The field does not get the focus again by itself.
        try await host.expectNoFocus(of: field)
    }

    @Test func anUnknownCaptureStateRemovesTheFocusAndDisablesTheField() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()

        host.setCapture(.unspecified)
        try await host.waitUntil {
            !field.isFirstResponder && !field.isEnabled && !host.conditions.callerFocus
        }
    }

    /// The app switcher shows an inactive scene. The system biometric prompt
    /// also makes the scene inactive.
    @Test(arguments: [ScenePhase.inactive, ScenePhase.background])
    func aSceneThatIsNotActiveRemovesTheFocusAndDisablesTheField(phase: ScenePhase) async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()

        host.conditions.phase = phase
        try await host.waitUntil {
            !field.isFirstResponder && !field.isEnabled && !host.conditions.callerFocus
        }

        host.conditions.phase = .active
        try await host.waitUntil { field.isEnabled }
        try await host.expectNoFocus(of: field)
    }

    /// The focus binding of the caller stays valid: it reports the focus,
    /// and it can set the focus when no condition of the cover is true.
    @Test func theFocusBindingOfTheCallerStaysValid() async throws {
        let host = try FieldHost()
        defer { host.close() }
        let field = try await host.focusedTextField()
        try await host.waitUntil { host.conditions.callerFocus }

        host.setCapture(.active)
        try await host.waitUntil { !field.isFirstResponder && !host.conditions.callerFocus }
        host.setCapture(.inactive)
        try await host.waitUntil { field.isEnabled }

        host.conditions.focusRequests += 1
        try await host.waitUntil { field.isFirstResponder && host.conditions.callerFocus }
    }
}

/// The inputs and the outputs of the test screen. A hosting controller
/// outside a SwiftUI scene gets no scene phase from the system, so the test
/// sets it.
@MainActor
@Observable
private final class Conditions {
    var phase = ScenePhase.active
    /// The value of the focus binding of the caller.
    var callerFocus = false
    /// Each increment asks the caller to set the focus.
    var focusRequests = 0
}

private struct FieldScreen: View {
    let conditions: Conditions
    @FocusState private var callerFocus: Bool

    var body: some View {
        TextField("Amount", text: .constant("500.00"))
            .focused($callerFocus)
            .sensitiveTextEntry()
            .environment(\.scenePhase, conditions.phase)
            .onChange(of: callerFocus) { _, focus in
                conditions.callerFocus = focus
            }
            .onChange(of: conditions.focusRequests) {
                callerFocus = true
            }
    }
}

/// A key window with one sensitive text field.
@MainActor
private struct FieldHost {
    let window: UIWindow
    let conditions = Conditions()
    private let previousKeyWindow: UIWindow?

    init() throws {
        let scene = try #require(
            UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }.first
        )
        previousKeyWindow = scene.keyWindow
        window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(
            rootView: FieldScreen(conditions: conditions)
        )
        window.makeKeyAndVisible()
    }

    func close() {
        window.endEditing(true)
        window.isHidden = true
        previousKeyWindow?.makeKey()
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

    /// Checks for half a second that the field does not get the focus.
    func expectNoFocus(of field: UITextField) async throws {
        for _ in 0..<50 {
            window.layoutIfNeeded()
            #expect(!field.isFirstResponder)
            try await Task.sleep(for: .milliseconds(10))
        }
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
