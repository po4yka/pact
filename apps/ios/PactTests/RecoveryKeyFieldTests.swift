// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import PactRequests

/// The hidden rows of the recovery key with the text fields of the system. The characters arrive
/// before the focus moves to the next row, as on a slow device. The tests run inside the
/// application, because a field gets the focus only in a window with a window scene.
@MainActor
@Suite(.serialized) struct RecoveryKeyFieldTests {
    private static let key = "9c41e07b5fd2a836b1704ec928f6d35a6e0d97c4f3b85a12d7a94c600e52b8f1"

    @Observable final class Entry {
        var draft = RecoveryKeyDraft()
    }

    private struct Screen: View {
        @Bindable var entry: Entry

        var body: some View {
            Form { RecoveryKeyEntry(draft: $entry.draft) }
                .environment(\.scenePhase, .active)
        }
    }

    /// Types 23 characters. The focus gets time to move after each `together` characters.
    @Test(arguments: [1, 2, 20])
    func fastTypingKeepsEachCharacter(together: Int) async throws {
        try await withFields { entry, window in
            try await type(String(Self.key.prefix(23)), in: window, together: together)
            #expect(entry.draft.key == Self.key.prefix(23))
            #expect(entry.draft.rows[1] == "b1704ec")
        }
    }

    @Test func aCorrectionAfterFastTypingChangesOneRow() async throws {
        try await withFields { entry, window in
            try await type(String(Self.key.prefix(23)), in: window, together: 20)
            #expect(fields(in: window)[0].becomeFirstResponder())
            for character in Self.key.prefix(16) {
                fields(in: window)[0].insertText(String(character))
                try await wait(window) { true }
            }
            #expect(entry.draft.rows == [String(Self.key.prefix(16)), "b1704ec", "", ""])
        }
    }

    @Test func aPasteAfterTypedCharactersGivesOnlyTheKey() async throws {
        try await withFields { entry, window in
            try await type("9c41", in: window, together: 1)
            fields(in: window)[0].insertText(Self.key)
            try await wait(window) { true }
            #expect(entry.draft.key == Self.key && entry.draft.canSubmit)
        }
    }

    private func withFields(_ test: (Entry, UIWindow) async throws -> Void) async throws {
        let scene = try #require(
            UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }.first
        )
        let previous = scene.keyWindow
        let entry = Entry()
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: Screen(entry: entry))
        window.makeKeyAndVisible()
        defer {
            window.endEditing(true)
            window.isHidden = true
            previous?.makeKey()
        }
        try await wait(window) { fields(in: window).count == 4 && fields(in: window)[0].isEnabled }
        #expect(fields(in: window)[0].becomeFirstResponder())
        try await test(entry, window)
    }

    private func type(_ text: String, in window: UIWindow, together: Int) async throws {
        for (index, character) in text.enumerated() {
            let active = fields(in: window).first { $0.isFirstResponder }
            try #require(active).insertText(String(character))
            if (index + 1).isMultiple(of: together) {
                try await wait(window) {
                    index + 1 < 16 || fields(in: window)[1].isFirstResponder
                }
            }
        }
    }

    private func wait(_ window: UIWindow, for condition: () -> Bool) async throws {
        for turn in 0..<500 where turn == 0 || !condition() {
            window.layoutIfNeeded()
            try await Task.sleep(for: .milliseconds(10))
        }
        #expect(condition())
    }

    private func fields(in view: UIView) -> [UITextField] {
        if let field = view as? UITextField { return [field] }
        return view.subviews.flatMap { fields(in: $0) }
    }
}
