// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import UIKit

/// The send screen (docs/DESIGN.md §5.5): the carrier line, the candidate
/// line and "Send". The first send of the process shows the full carrier
/// explanation before the share sheet. Pact never records the app that the
/// user selects.
struct SendScreen: View {
    let model: InboxModel
    let kind: SendKind

    @State private var explaining = false
    @State private var shareAfterExplanation = false

    var body: some View {
        List {
            Section {
                Text(
                    requestsText(
                        "The app that you send with can see that you send Pact data, and to whom."
                    )
                )
            } footer: {
                Text(requestsText("The message format is a candidate."))
                    .foregroundStyle(Color(uiColor: .label))
                    .accessibilityIdentifier("send.format")
            }
            Section {
                Button {
                    if model.carrierExplanationPending {
                        explaining = true
                    } else {
                        share()
                    }
                } label: {
                    Text(requestsText("Send"))
                        .font(.title3.bold())
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
                .accessibilityIdentifier("send.action")
            }
        }
        .navigationTitle(Text(title))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $explaining, onDismiss: shareAfterDismissal) {
            ConfirmationSheet(
                title: requestsText("Before you send"),
                message: requestsText(
                    """
                    The app that you send with can see that you send Pact data, and to whom. \
                    It cannot read the message. The company that runs the app can keep this \
                    information and give it to others.
                    """
                ),
                action: requestsText("Continue"),
                destructive: false,
                identifier: "send.explanation"
            ) {
                shareAfterExplanation = true
            }
        }
    }

    private var title: LocalizedStringResource {
        switch kind {
        case .request: requestsText("Send the request")
        case .answer: requestsText(key: "Send the answer.title", "Send the answer")
        }
    }

    /// The share sheet opens only after the explanation closes, because a
    /// closing sheet cannot present a view controller.
    private func shareAfterDismissal() {
        guard shareAfterExplanation else { return }
        shareAfterExplanation = false
        share()
    }

    private func share() {
        Task {
            guard let text = await model.delivery(kind) else { return }
            model.markCarrierExplained()
            SharePresenter.present(text)
        }
    }
}

/// Presents the system share sheet with plain text over the top view
/// controller of the active scene.
enum SharePresenter {
    static func present(_ text: String) {
        present(UIActivityViewController(activityItems: [text], applicationActivities: nil))
    }

    static func present(_ sheet: UIActivityViewController) {
        let scene = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
        guard var top = scene?.keyWindow?.rootViewController else { return }
        while let presented = top.presentedViewController { top = presented }
        if let popover = sheet.popoverPresentationController {
            popover.sourceView = top.view
            popover.sourceRect = CGRect(
                x: top.view.bounds.midX,
                y: top.view.bounds.midY,
                width: 0,
                height: 0
            )
            popover.permittedArrowDirections = []
        }
        top.present(sheet, animated: true)
    }
}
