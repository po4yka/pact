// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Testing
    import UIKit

    @testable import Pact
    @testable import PactCoreFFI
    @testable import PactRequests

    /// The recovery key stays when the system builds the archive sheet again, for the reason in
    /// ``SheetRebuildTests``. It does not stay after the sheet, the step or the open journal.
    @MainActor
    @Suite(.serialized) struct ArchiveKeyTests {
        @Test func theTypedKeyStaysWhenTheSystemBuildsTheSheetAgain() async throws {
            let model = try await open(hasIdentity: false)
            let editor = typing()
            let first = try SheetHost(panel(editor, model))
            let field = try await key(in: first)
            field.text = "abcdef1234"
            field.sendActions(for: .editingChanged)
            try await first.wait { editor.key == "abcdef1234" }
            first.close()

            let rebuilt = try SheetHost(panel(editor, model))
            defer { rebuilt.close() }
            #expect(try await key(in: rebuilt).text == "abcdef1234")
            #expect(editor.file == Data([1]))
        }

        @Test func theNewKeyStaysWhenTheSystemBuildsTheSheetAgain() async throws {
            let model = try await open(hasIdentity: true)
            let editor = ArchiveEditor()
            let first = try SheetHost(panel(editor, model))
            try await first.wait { editor.recovered != nil }
            await editor.perform(.export(haptics: true), in: model)
            #expect(editor.key == ArchiveSession.key)
            first.close()

            let rebuilt = try SheetHost(panel(editor, model))
            defer { rebuilt.close() }
            try await Task.sleep(for: .milliseconds(300))
            #expect(editor.key == ArchiveSession.key)
            #expect(editor.output != nil)
            #expect(editor.recovered != nil)
        }

        @Test func theKeyOfAnExportThatRunsDuringTheRebuildArrives() async throws {
            let session = ArchiveSession(hasIdentity: true)
            let model = SavedInbox(session: session)
            await model.update(.list)
            let editor = ArchiveEditor()
            let first = try SheetHost(panel(editor, model))
            try await first.wait { editor.recovered != nil }
            session.hold()
            let export = Task { await editor.perform(.export(haptics: true), in: model) }
            try await first.wait { model.busy }
            first.close()

            let rebuilt = try SheetHost(panel(editor, model))
            defer { rebuilt.close() }
            try await rebuilt.wait { list(in: rebuilt.window) }
            #expect(list(in: rebuilt.window))
            try await Task.sleep(for: .milliseconds(200))
            session.release()
            await export.value
            #expect(editor.key == ArchiveSession.key)
            #expect(!editor.failed)
        }

        @Test func theBackgroundRemovesTheKeyAndClosesTheSheet() async throws {
            let owner = Owner(typing())
            let editor = try #require(owner.editor)
            let host = try await present(owner, try await open(hasIdentity: false))
            defer { host.close() }

            owner.phase = .background
            try await host.wait { owner.editor == nil }
            #expect(owner.editor == nil)
            expectNothing(in: editor)
        }

        /// The sheet has no content here, as while the system builds it again. Only the view that
        /// presents it can remove the key.
        @Test func theBackgroundRemovesTheKeyWhenTheSheetHasNoContent() async throws {
            let owner = Owner(typing())
            let editor = try #require(owner.editor)
            let model = SavedInbox(session: ArchiveSession(hasIdentity: false))
            let host = try await present(owner, model)
            defer { host.close() }
            #expect(editor.key == "abcdef12")

            owner.phase = .background
            try await host.wait { owner.editor == nil }
            #expect(owner.editor == nil)
            expectNothing(in: editor)
        }

        @Test func aDismissedSheetRemovesTheKey() async throws {
            let owner = Owner(typing())
            let editor = try #require(owner.editor)
            let host = try await present(owner, try await open(hasIdentity: false))
            defer { host.close() }
            let shown = try #require(host.window.rootViewController?.presentedViewController)
            let presentation = try #require(shown.presentationController)

            shown.dismiss(animated: false)
            presentation.delegate?.presentationControllerDidDismiss?(presentation)
            try await host.wait { owner.editor == nil }
            #expect(owner.editor == nil)
            expectNothing(in: editor)
        }

        @Test func theCloseActionRemovesTheKey() async throws {
            let owner = Owner(typing())
            let editor = try #require(owner.editor)
            sheet(owner, try await open(hasIdentity: false)).close(editor)
            #expect(owner.editor == nil)
            expectNothing(in: editor)
        }

        @Test func aNewFileRemovesTheKey() async throws {
            let editor = typing()
            let missing = URL.temporaryDirectory.appending(path: UUID().uuidString)
            editor.read(missing, type: .archive, in: try await open(hasIdentity: false))
            expectNothing(in: editor)
        }

        @Test func theEndOfThePresentationRemovesTheKey() async throws {
            let owner = Owner(typing())
            let editor = try #require(owner.editor)
            sheet(owner, try await open(hasIdentity: false)).presented.wrappedValue = nil
            #expect(owner.editor == nil)
            expectNothing(in: editor)

            editor.typedKey = "abcdef12"
            #expect(editor.key.isEmpty)
        }

        @Test func theLockRemovesTheKeyAndClosesTheSheet() async throws {
            let model = try await open(hasIdentity: false)
            let owner = Owner(typing())
            let editor = try #require(owner.editor)
            let host = try await present(owner, model)
            defer { host.close() }
            #expect(editor.key == "abcdef12")

            model.lock()
            try await host.wait { owner.editor == nil }
            #expect(owner.editor == nil)
            expectNothing(in: editor)
        }

        @Test func aResultAfterTheEndOfThePresentationIsNotKept() async throws {
            let session = ArchiveSession(hasIdentity: true)
            let model = SavedInbox(session: session)
            await model.update(.list)
            let editor = ArchiveEditor()
            session.hold()
            let export = Task { await editor.perform(.export(haptics: true), in: model) }
            while !model.busy { try await Task.sleep(for: .milliseconds(5)) }
            editor.retire()
            session.release()
            await export.value
            expectNothing(in: editor)
        }

        @Test func aFileReadAfterTheEndOfThePresentationIsNotKept() async throws {
            let file = URL.temporaryDirectory.appending(path: "\(UUID().uuidString).pact")
            try Data([1]).write(to: file)
            defer { try? FileManager.default.removeItem(at: file) }
            let session = ArchiveSession(hasIdentity: true)
            let model = SavedInbox(session: session)
            await model.update(.list)

            let kept = ArchiveEditor()
            kept.read(file, type: .capsule, in: model)
            try await finish(kept)
            #expect(kept.checkedFile != nil)
            #expect(session.fileChecks == 1)

            let early = ArchiveEditor()
            early.read(file, type: .capsule, in: model)
            early.retire()
            try await finish(early)
            expectNothing(in: early)
            #expect(session.fileChecks == 1)

            let late = ArchiveEditor()
            session.hold()
            late.read(file, type: .capsule, in: model)
            while session.fileChecks == 1 { try await Task.sleep(for: .milliseconds(5)) }
            late.retire()
            session.release()
            try await finish(late)
            expectNothing(in: late)
        }

        @Test func theEndOfTheStepRemovesTheKey() async throws {
            let typed = typing()
            #expect(typed.takeRestore() == nil)
            typed.typedKey = ArchiveSession.key
            let restore = try #require(typed.takeRestore())
            #expect(typed.key.isEmpty)
            #expect(typed.takeRestore() == nil)
            await typed.perform(restore, in: try await open(hasIdentity: false))
            #expect(typed.key.isEmpty)
            #expect(typed.file == nil)
            #expect(typed.recovered != nil)

            let model = try await open(hasIdentity: true)
            let new = ArchiveEditor()
            await new.perform(.export(haptics: true), in: model)
            #expect(new.key == ArchiveSession.key)
            new.forget()
            expectNothing(in: new)
        }

        private func expectNothing(
            in editor: ArchiveEditor,
            sourceLocation: SourceLocation = #_sourceLocation
        ) {
            #expect(editor.key.isEmpty, sourceLocation: sourceLocation)
            #expect(editor.file == nil, sourceLocation: sourceLocation)
            #expect(editor.checkedFile == nil, sourceLocation: sourceLocation)
            #expect(editor.output == nil, sourceLocation: sourceLocation)
            #expect(editor.document == nil, sourceLocation: sourceLocation)
            #expect(editor.recovered == nil, sourceLocation: sourceLocation)
        }

        private func finish(_ editor: ArchiveEditor) async throws {
            while editor.reading { try await Task.sleep(for: .milliseconds(5)) }
        }

        private func sheet(_ owner: Owner, _ model: SavedInbox) -> ArchiveSheet {
            ArchiveSheet(
                editor: Binding(get: { owner.editor }, set: { owner.editor = $0 }),
                model: model,
                showRequests: nil
            )
        }

        private func present(_ owner: Owner, _ model: SavedInbox) async throws -> SheetHost {
            let host = try SheetHost(PresentingView(owner: owner, model: model))
            let shown = { host.window.rootViewController?.presentedViewController != nil }
            try await host.wait(for: shown)
            #expect(shown())
            return host
        }

        private func list(in view: UIView) -> Bool {
            view is UICollectionView || view.subviews.contains { list(in: $0) }
        }

        private func open(hasIdentity: Bool) async throws -> SavedInbox {
            let model = SavedInbox(session: ArchiveSession(hasIdentity: hasIdentity))
            await model.update(.list)
            #expect(model.snapshot?.hasIdentity == hasIdentity)
            return model
        }

        private func typing() -> ArchiveEditor {
            let editor = ArchiveEditor()
            editor.file = Data([1])
            editor.typedKey = "abcdef12"
            return editor
        }

        private func panel(_ editor: ArchiveEditor, _ model: SavedInbox) -> ArchivePanel {
            ArchivePanel(editor: editor, model: model, showRequests: nil) {
                Issue.record("The sheet that the system builds again must not close")
            }
        }

        private func key(in host: SheetHost) async throws -> UITextField {
            try await host.wait { secureField(in: host.window) != nil }
            return try #require(secureField(in: host.window))
        }

        private func secureField(in view: UIView) -> UITextField? {
            if let field = view as? UITextField, field.isSecureTextEntry { return field }
            for child in view.subviews {
                if let match = secureField(in: child) { return match }
            }
            return nil
        }
    }

    @Observable
    private final class Owner {
        var editor: ArchiveEditor?
        var phase = ScenePhase.active
        init(_ editor: ArchiveEditor) { self.editor = editor }
    }

    private struct PresentingView: View {
        @Bindable var owner: Owner
        let model: SavedInbox

        var body: some View {
            Color.clear.modifier(
                ArchiveSheet(editor: $owner.editor, model: model, showRequests: nil)
            )
            .environment(\.scenePhase, owner.phase)
        }
    }
#endif
