// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactHandover
import SwiftUI
import UIKit

/// The send screen (docs/DESIGN.md §5.5): the recipient, the carrier notice
/// and the send action. The first send of the process shows the full carrier
/// explanation before the share sheet. Pact never records the app that the
/// user selects.
struct SendScreen: View {
    let model: InboxModel
    let kind: SendKind

    private enum Method {
        case text, save, share, bluetooth
    }

    @State private var method = Method.text
    #if DEBUG
        @State private var document: TransferFile?
        @State private var nearby = false
        @State private var showingQR = false
        @Environment(\.nearbyScanner) private var scanner
    #endif
    @State private var explaining = false
    @State private var shareAfterExplanation = false
    @State private var failed = false

    private var deliveryNotes: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(
                requestsText(
                    "Make sure it reaches this person. Pact cannot verify delivery."
                )
            )
            .font(.headline)
            Text(requestsText("The other app sees who receives your Pact data."))
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("send.deliveryNotice")
            Text(requestsText("Trial format. Use test data only."))
                .font(.body)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("send.format")
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder private var recipientAndDeadline: some View {
        if let recipient = model.selectedContact {
            Section {
                DeviceIdentity(
                    name: recipient.name,
                    fingerprint: recipient.fingerprint,
                    alias: recipient.localAlias
                )
                .accessibilityIdentifier("send.recipient")
            } header: {
                Text(requestsText("Recipient"))
            }
        }
        if let deadline {
            Section {
                DeadlineText(
                    expiresAt: deadline.expiresAt,
                    freshness: deadline.freshness,
                    now: nil
                )
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    var body: some View {
        List {
            recipientAndDeadline
            Section {
                deliveryNotes
            }
            #if DEBUG
                if model.selectedContact != nil {
                    Section {
                        Button(requestsText("Show QR codes")) { showingQR = true }
                        Button(requestsText("Share a .pact file")) { send(.share) }
                        Button(requestsText("Save a .pact file")) { send(.save) }
                        if scanner != nil {
                            Button(requestsText("Send via Bluetooth")) { send(.bluetooth) }
                        }
                    }
                }
            #endif
        }
        .safeAreaInset(edge: .bottom) { sendButton }
        #if DEBUG
            .modifier(TransferExport(document: $document))
            .sheet(isPresented: $showingQR) { QrSend(model: model, kind: kind) }
            .sheet(isPresented: $nearby) {
                if let scanner {
                    NearbyTransfer(
                        scanner: scanner,
                        send: {
                            guard let bytes = await model.delivery(kind) else { return nil }
                            return try? TrialTransfer.file(bytes, revocation: false)
                        }
                    )
                }
            }
        #endif
        .alert(
            Text(
                requestsText(
                    "Pact could not prepare the data to send. Go back to the request and try again."
                )
            ),
            isPresented: $failed
        ) {
            Button(requestsText("Close"), role: .cancel) {}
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

    private var sendButton: some View {
        Button {
            send(.text)
        } label: {
            Text(requestsText("Send as text"))
                .font(.title3.bold())
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        .accessibilityIdentifier("send.action")
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(.bar)
    }

    private var deadline: SentDeadline? {
        switch kind {
        case .request: model.outgoingDeadline
        case .answer: model.answerDeadline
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

    private func send(_ selected: Method) {
        method = selected
        if model.carrierExplanationPending {
            explaining = true
        } else {
            share()
        }
    }

    private func share() {
        let selected = method
        Task {
            guard let packet = await model.delivery(kind) else {
                failed = model.route == .send(kind)
                return
            }
            model.markCarrierExplained()
            #if DEBUG
                if selected == .bluetooth {
                    nearby = true
                    return
                }
                if selected != .text,
                    let bytes = try? TrialTransfer.file(packet, revocation: false)
                {
                    let file = TransferFile(bytes, type: .capsule)
                    if selected == .save { document = file } else { file.share() }
                }
            #endif
            if selected == .text {
                let note = requestsText(
                    "This is a Pact message. To open it, copy the whole text and paste it in the Pact app."
                )
                SharePresenter.present(CapsuleText.message(note: String(localized: note), packet))
            }
        }
    }
}

/// Presents the system share sheet with plain text over the top view
/// controller of the active scene.
enum SharePresenter {
    private weak static var shown: UIActivityViewController?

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
        present(sheet, above: top)
    }

    static func present(_ sheet: UIActivityViewController, above top: UIViewController) {
        shown = sheet
        top.present(sheet, animated: true)
    }

    /// Closes the open share sheet. SwiftUI does not close it with the screen that opened it.
    static func dismiss() {
        shown?.presentingViewController?.dismiss(animated: false)
        shown = nil
    }
}
