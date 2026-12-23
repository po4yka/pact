// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// A confirmation with a title, a message, one action and "Cancel".
///
/// The sheet replaces a system alert: the text of a system alert does not grow
/// to all Dynamic Type sizes, and the accessibility audit reports it. The sheet
/// has the layout of ``ApprovalConfirmationSheet``: the message, the action
/// below it, and "Cancel" in the navigation bar. The action has the destructive role
/// only when `destructive` is true. The labels use a bold 20 pt font, because
/// white on the system blue passes the contrast check only as large text.
/// The action runs before the dismissal, so that the owner of the sheet
/// knows that this dismissal is not a cancel.
struct ConfirmationSheet: View {
    let title: LocalizedStringResource
    let message: LocalizedStringResource
    var detail: String? = nil
    let action: LocalizedStringResource
    let destructive: Bool
    let identifier: String
    let onAction: () -> Void

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text(message)
                        .accessibilityIdentifier("\(identifier).message")
                    if let detail { Text(verbatim: detail.inValueOrder()).font(.body.monospaced()) }
                }
                Section {
                    VStack(spacing: 12) {
                        Button(role: destructive ? .destructive : nil) {
                            onAction()
                            dismiss()
                        } label: {
                            Text(action)
                                .font(.title3.bold())
                                .multilineTextAlignment(.center)
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(destructive ? Color(uiColor: .systemRed) : nil)
                        .accessibilityIdentifier("\(identifier).action")
                    }
                    .controlSize(.large)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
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
