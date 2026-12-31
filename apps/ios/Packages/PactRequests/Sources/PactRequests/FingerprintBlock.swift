// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// The clip of a fingerprint. The system does not send it to another device of the user
/// (docs/ARCHITECTURE.md §16.3).
struct FingerprintClip {
    let items: [[String: Any]]
    let options: [UIPasteboard.OptionsKey: Any] = [.localOnly: true]

    init(_ fingerprint: String) {
        items = [[UTType.utf8PlainText.identifier: fingerprint.fingerprintCode]]
    }

    func write(to pasteboard: UIPasteboard) {
        pasteboard.setItems(items, options: options)
        Self.last = (pasteboard.name, pasteboard.changeCount)
    }

    /// The pasteboard and its change count after the last copy.
    private static var last: (UIPasteboard.Name, Int)?

    /// True until another copy replaces the clip. This does not read the clip, so the system shows
    /// no message. A restart of Pact forgets the copy.
    static func isLast(on pasteboard: UIPasteboard) -> Bool {
        guard let last else { return false }
        return last == (pasteboard.name, pasteboard.changeCount)
    }
}

/// The full fingerprint of a device below its label.
struct FingerprintBlock: View {
    let fingerprint: String
    var large = true
    /// The device name for VoiceOver. The block has the copy action only with this name.
    var copyOwner: String?
    /// Opens the sheet with large rows. The block has the button only with this action.
    var enlarge: (() -> Void)?
    /// The number of copies since the confirmation was last hidden. Both layouts share it.
    @State private var copies = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let copyOwner {
                ViewThatFits(in: .horizontal) {
                    HStack {
                        label
                        Spacer()
                        actions(of: copyOwner)
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        label
                        actions(of: copyOwner)
                    }
                }
                .task(id: copies) {
                    guard copies > 0 else { return }
                    try? await Task.sleep(for: .seconds(2))
                    guard !Task.isCancelled else { return }
                    copies = 0
                }
            } else {
                label
            }
            FingerprintText(fingerprint, large: large)
        }
        .foregroundStyle(Color(uiColor: .label))
    }

    private var label: some View {
        Text(requestsText("Device fingerprint")).font(.subheadline)
    }

    private func actions(of owner: String) -> some View {
        HStack(spacing: 8) {
            if let enlarge {
                Button(action: enlarge) {
                    Image(systemName: "arrow.up.left.and.arrow.down.right")
                        .font(.subheadline.weight(.semibold))
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(.rect)
                }
                .buttonStyle(.borderless)
                .tint(Color(uiColor: .label))
                .accessibilityLabel(Text(requestsText("Show device fingerprint in large text")))
                .accessibilityValue(Text(verbatim: owner))
                .accessibilityIdentifier("fingerprint.enlarge")
            }
            copyButton(of: owner)
        }
    }

    /// The hidden text keeps the width, so the confirmation does not change the layout. The
    /// borderless style keeps a tap on the row of a list from the button.
    private func copyButton(of owner: String) -> some View {
        Button {
            FingerprintClip(fingerprint).write(to: .general)
            copies += 1
            AccessibilityNotification.Announcement(String(localized: requestsText("Copied"))).post()
        } label: {
            ZStack(alignment: .trailing) {
                copyLabel(copied: true).opacity(copies > 0 ? 1 : 0)
                copyLabel(copied: false).opacity(copies > 0 ? 0 : 1)
            }
            .font(.subheadline.weight(.semibold))
            .frame(minHeight: 44)
            .contentShape(.rect)
        }
        .buttonStyle(.borderless)
        .tint(Color(uiColor: .label))
        .accessibilityLabel(Text(requestsText("Copy device fingerprint")))
        .accessibilityValue(Text(verbatim: owner))
        .accessibilityInputLabels([
            Text(requestsText("Copy")), Text(requestsText("Copy device fingerprint")),
        ])
        .accessibilityIdentifier("fingerprint.copy")
    }

    /// A `Label` in a list moves the row separator to its text.
    private func copyLabel(copied: Bool) -> some View {
        HStack(spacing: 6) {
            Image(systemName: copied ? "checkmark" : "doc.on.doc")
            Text(copied ? requestsText("Copied") : requestsText("Copy"))
        }
    }
}
