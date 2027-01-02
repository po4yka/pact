// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import Pact
@testable import PactCoreFFI
@testable import PactRequests

/// When the user opens an iPhone Duo, the system drops the content of a sheet and builds it again,
/// while the presenting view stays. These tests also exercise that change on a regular iPhone.
/// The tests run inside the application, because a window needs a window scene.
@MainActor
@Suite(.serialized) struct SheetRebuildTests {
    /// The amount has a line break, as pasted text can have.
    @Test func theInputStaysWhenTheSystemBuildsTheSheetAgain() async throws {
        let editor = PaymentEditor()
        let first = try SheetHost(PaymentForm(editor: editor) {})
        try await first.view(UITextView.self).insertText("77.10\n")
        first.close()

        let rebuilt = try SheetHost(PaymentForm(editor: editor) {})
        defer { rebuilt.close() }
        #expect(try await rebuilt.view(UITextView.self).text == "77.10")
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
        @Test func aRebuiltScannerKeepsThePartsAndDeliversOnce() throws {
            let bytes = Data((0..<1100).map { UInt8(truncatingIfNeeded: $0 * 7) })
            let parts = try TrialQr.parts(.capsule, bytes: bytes)
            let session = ScanSession(.capsule)
            var messages: [Data] = []
            let scan = QrScan(
                scanner: PairingScanner { _ in Color.clear },
                session: session,
                instruction: requestsText("Scan QR codes")
            ) { data in
                messages.append(data)
                return true
            }
            let first = try SheetHost(scan)
            let start = try parts.next()
            #expect(!session.read(start, receive: scan.receive))
            #expect(session.progress?.read == 1)
            first.close()
            let rebuilt = try SheetHost(scan)
            defer { rebuilt.close() }
            for _ in 1..<parts.total { _ = session.read(try parts.next(), receive: scan.receive) }
            session.reset()
            #expect(!session.read(start, receive: scan.receive))
            #expect(session.progress == nil)
            #expect(messages == [bytes])
        }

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

        @Test func theRemoteCodeStaysWhenTheSystemBuildsTheSheetAgain() async throws {
            let code = checkCode("abcdef12")
            let editor = RemoteEditor()
            _ = editor.start()
            editor.show(remoteCheck)
            let first = try SheetHost(remotePanel(editor))
            let field = try await first.view(UITextView.self)
            field.text = code
            field.delegate?.textViewDidChange?(field)
            try await first.wait { editor.check.input.text == code }
            editor.check.verified = true
            first.close()

            let rebuilt = try SheetHost(remotePanel(editor))
            defer { rebuilt.close() }
            #expect(try await rebuilt.view(UITextView.self).text == code)
            #expect(try await rebuilt.view(UISwitch.self).isOn)
        }

        private func checkCode(_ group: String) -> String {
            "pact-check1:" + Array(repeating: group, count: 16).joined(separator: " ")
        }

        private var remoteCheck: RemoteProgress {
            RemoteProgress(
                stage: "first",
                delivery: "Signal",
                verification: "Telegram",
                witnesses: [],
                peer: "",
                packet: Data(),
                reference: Data(),
                code: checkCode("12345678"),
                method: "",
                expires: .distantPast
            )
        }

        private func remotePanel(_ editor: RemoteEditor) -> RemotePanel {
            let session = TrialRequestSession(signer: PromptFreeTrialSigner())
            return RemotePanel(editor: editor, model: SavedInbox(session: session)) {}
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

    func view<Match: UIView>(_ type: Match.Type) async throws -> Match {
        try await wait { first(type, in: window) != nil }
        return try #require(first(type, in: window))
    }

    func wait(for condition: () -> Bool) async throws {
        for _ in 0..<200 where !condition() {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(10))
        }
    }

    private func first<Match: UIView>(_ type: Match.Type, in view: UIView) -> Match? {
        if let match = view as? Match { return match }
        for child in view.subviews {
            if let match = first(type, in: child) { return match }
        }
        return nil
    }
}
