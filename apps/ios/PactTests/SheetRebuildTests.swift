// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI
import Testing
import UIKit

@testable import Pact
@testable import PactRequests

/// When the user opens an iPhone Duo, the system drops the content of a sheet and builds it again,
/// while the presenting view stays. Each rebuild test builds the content two times for one
/// presentation, because the simulator of CI cannot change the display. The tests run inside the
/// application, because a window needs a window scene.
@MainActor
@Suite(.serialized) struct SheetRebuildTests {
    @Test func theInputStaysWhenTheSystemBuildsTheSheetAgain() async throws {
        let editor = PaymentEditor()
        let first = try SheetHost(PaymentForm(editor: editor) {})
        let field = try await first.field()
        field.text = "77.10"
        field.sendActions(for: .editingChanged)
        first.close()

        let rebuilt = try SheetHost(PaymentForm(editor: editor) {})
        defer { rebuilt.close() }
        #expect(try await rebuilt.field().text == "77.10")
        #expect(editor.draft.amount == "77.10")
    }

    @Test func theBackgroundClearsTheInputAndClosesTheSheet() async throws {
        let editor = PaymentEditor()
        editor.draft.amount = "77.10"
        editor.deferred = true
        editor.editing = .amount
        var closed = 0
        let host = try SheetHost(PaymentForm(editor: editor) { closed += 1 }, phase: .background)
        defer { host.close() }

        try await host.wait { closed > 0 }
        #expect(closed == 1)
        #expect(editor.draft == PaymentDraft())
        #expect(!editor.deferred)
        #expect(editor.editing == nil)
    }

    #if DEBUG
        @Test func theBackgroundClearsTheProposal() async throws {
            let editor = ActionEditor()
            editor.action.place = "School"
            editor.editing = .place
            editor.reviewed = .contactCheck
            var closed = 0
            let session = TrialRequestSession(signer: PromptFreeTrialSigner())
            let form = ActionForm(
                editor: editor,
                model: InboxModel(session: session),
                directory: SavedInbox(session: session)
            ) { closed += 1 }
            let host = try SheetHost(form, phase: .background)
            defer { host.close() }

            try await host.wait { closed > 0 }
            #expect(closed == 1)
            #expect(editor.action == FamilyAction())
            #expect(editor.editing == nil)
            #expect(editor.reviewed == nil)
        }
    #endif
}

/// A window with the content of a sheet.
@MainActor
private struct SheetHost {
    private let window: UIWindow

    init(_ content: some View, phase: ScenePhase = .active) throws {
        let scene = try #require(
            UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }.first
        )
        window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(
            rootView: content.environment(\.scenePhase, phase)
        )
        window.isHidden = false
    }

    func close() {
        window.isHidden = true
        window.rootViewController = nil
    }

    func field() async throws -> UITextField {
        try await wait { first(in: window) != nil }
        return try #require(first(in: window))
    }

    func wait(for condition: () -> Bool) async throws {
        for _ in 0..<200 where !condition() {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(10))
        }
    }

    private func first(in view: UIView) -> UITextField? {
        if let field = view as? UITextField { return field }
        return view.subviews.lazy.compactMap { first(in: $0) }.first
    }
}
