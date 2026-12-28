// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// A confirmation with a title, its content, one action and "Cancel".
///
/// The sheet replaces a system alert: the text of a system alert does not grow
/// to all Dynamic Type sizes, and the accessibility audit reports it. The sheet
/// has the layout of ``ApprovalConfirmationSheet``: the content, the action
/// below it, and "Cancel" in the navigation bar. The action has the destructive role
/// only when `destructive` is true. The labels use a bold 20 pt font, because
/// white on the system blue passes the contrast check only as large text.
/// The action runs before the dismissal, so that the owner of the sheet
/// knows that this dismissal is not a cancel.
struct ConfirmationSheet<Content: View>: View {
    let title: LocalizedStringResource
    let action: LocalizedStringResource
    let destructive: Bool
    let identifier: String
    let onAction: () -> Void
    @ViewBuilder let content: Content

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                content
                Section {
                    ConfirmationButton(
                        title: action,
                        destructive: destructive,
                        identifier: "\(identifier).action"
                    ) {
                        onAction()
                        dismiss()
                    }
                }
            }
            .navigationTitle(Text(title))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button {
                        dismiss()
                    } label: {
                        Text(requestsText("Cancel"))
                    }
                    .accessibilityIdentifier("\(identifier).cancel")
                }
            }
        }
    }
}

extension ConfirmationSheet where Content == ConfirmationMessage {
    /// Shows a message, with an optional detail below it.
    init(
        title: LocalizedStringResource,
        message: LocalizedStringResource,
        detail: String? = nil,
        action: LocalizedStringResource,
        destructive: Bool,
        identifier: String,
        onAction: @escaping () -> Void
    ) {
        self.init(
            title: title,
            action: action,
            destructive: destructive,
            identifier: identifier,
            onAction: onAction
        ) {
            ConfirmationMessage(message: message, detail: detail, identifier: identifier)
        }
    }
}

/// The text of a confirmation that has no layout of its own.
struct ConfirmationMessage: View {
    let message: LocalizedStringResource
    let detail: String?
    let identifier: String

    var body: some View {
        Section {
            Text(message)
                .accessibilityIdentifier("\(identifier).message")
            if let detail { Text(verbatim: detail.inValueOrder()).font(.body.monospaced()) }
        }
    }
}

/// The large button below the content of a list.
struct ConfirmationButton: View {
    let title: LocalizedStringResource
    var destructive = false
    let identifier: String
    let action: () -> Void

    var body: some View {
        Button(role: destructive ? .destructive : nil, action: action) {
            Text(title)
                .font(.title3.bold())
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .tint(Color(uiColor: destructive ? .systemRed : .systemBlue))
        .accessibilityIdentifier(identifier)
        .controlSize(.large)
        .listRowBackground(Color.clear)
        .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
    }
}
