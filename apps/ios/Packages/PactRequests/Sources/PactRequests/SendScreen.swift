// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI
import UIKit

/// The send screen (docs/DESIGN.md §5.5): the carrier line, the candidate
/// line and "Send as text". The first send of the process shows the full carrier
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
    @Environment(\.horizontalSizeClass) private var sizeClass

    var body: some View {
        List {
            if let recipient = model.selectedContact {
                Section {
                    DeviceIdentity(name: recipient.name, fingerprint: recipient.fingerprint)
                        .accessibilityIdentifier("send.recipient")
                } header: {
                    Text(requestsText("Recipient"))
                }
            }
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
            sendText
            #if DEBUG
                if model.selectedContact != nil {
                    Section {
                        Button(requestsText("Show QR codes")) { showingQR = true }
                        Button(requestsText("Share Pact file")) { send(.share) }
                        Button(requestsText("Save Pact file")) { send(.save) }
                        if scanner != nil {
                            Button(requestsText("Send via Bluetooth")) { send(.bluetooth) }
                        }
                    }
                }
            #endif
        }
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
        .safeAreaInset(edge: .bottom) { sendButton }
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

    private var sendText: some View {
        Section {
            Text(
                requestsText(
                    "Choose the correct chat in the other app. Opening the share sheet does not confirm delivery."
                )
            )
        }
    }

    /// The button is below the list and is not a row of it. The accessibility audit reports
    /// partial Dynamic Type for a large button in a list row (see ``PairingPage``). The button
    /// has the edges of the cards of the list.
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
        .padding(.horizontal, PairingPage<EmptyView>.margin(sizeClass))
        .padding(.vertical, 8)
        .background(Color(uiColor: .systemGroupedBackground))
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
            guard let packet = await model.delivery(kind) else { return }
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
            if selected == .text { SharePresenter.present(CapsuleText.encode(packet)) }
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
