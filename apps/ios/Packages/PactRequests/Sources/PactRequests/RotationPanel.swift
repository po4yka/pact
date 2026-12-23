// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct RotationPanel: View {
        let model: SavedInbox
        let contact: SavedContact
        @State private var step: DeviceRotation?
        @State private var keys: ReceiveGeneration?
        @State private var importing = false
        @State private var reading = false
        @State private var failed = false
        @State private var pending: PortableAction?
        @State private var document: TransferFile?

        var body: some View {
            List {
                if model.trust.paused(contact) {
                    Text(verbatim: contact.name)
                    Text(verbatim: contact.fingerprint.inValueOrder()).font(.caption.monospaced())
                    ContactTrustLabel(contact: contact, trust: model.trust)
                } else if let step {
                    Text(instructions(step))
                    Section {
                        Text(verbatim: contact.name)
                        Text(verbatim: contact.fingerprint.inValueOrder()).font(
                            .caption.monospaced()
                        )
                    }
                    if !step.packet.isEmpty {
                        delivery(step.packet)
                    }
                    Section {
                        Button(requestsText("Open a key change file")) { importing = true }
                        if let keys, !step.requestsPaused,
                            keys.generation == 1 || keys.pending.contains(contact.id)
                        {
                            Button(requestsText("Create a key offer")) {
                                pending = .startRotation(contact.id)
                            }
                        }
                    }
                }
                if model.busy || reading { ProgressView() }
            }
            .navigationTitle(Text(requestsText("Change receive key")))
            .navigationBarTitleDisplayMode(.inline)
            .disabled(model.busy || reading)
            .task { await perform(.rotation(contact.id)) }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.device.content]
            ) { result in
                guard let url = try? result.get() else { failed = true; return }
                read(url)
            }
            .sheet(isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }))
            {
                if let pending { confirmation(pending) }
            }
            .alert(Text(DeviceFileFailure.rotation.message), isPresented: $failed) {}
        }

        private func delivery(_ bytes: Data) -> some View {
            let file = TransferFile(bytes, type: .device)
            return Section {
                Button(requestsText("Save key change file")) { document = file }
                Button(requestsText("Share key change file")) { file.share() }
            }
        }

        private func confirmation(_ action: PortableAction) -> some View {
            ConfirmationSheet(
                title: requestsText("Change receive key"),
                message: warning(action),
                detail: contact.name + "\n" + contact.fingerprint,
                action: requestsText("Confirm key change"),
                destructive: false,
                identifier: "rotation.confirm"
            ) {
                Task { await perform(action) }
            }
            .privacyCover()
        }

        private func warning(_ action: PortableAction) -> LocalizedStringResource {
            if case .startRotation = action {
                if let keys, keys.generation > 1 {
                    return requestsText(
                        "Send the selected phone the current device key offer. Deliver the final proof to finish."
                    )
                }
                return requestsText(
                    "This changes the receive key only for this contact. Requests pause until the exchange finishes. Before you start again, check that the contact received your last proof."
                )
            }
            return requestsText(
                "Check the device fingerprint first. Accepting an offer cancels open requests and stops delivery of saved replies. You may need to sign the next step."
            )
        }

        private func instructions(_ step: DeviceRotation) -> LocalizedStringResource {
            switch step.phase {
            case .idle:
                requestsText(
                    "Create an offer or open the offer from this contact. Exchange files only with the device below."
                )
            case .offer:
                requestsText(
                    "Send the offer to this contact. Then open the challenge they return. If the previous proof was lost, reopen their previous challenge to send the proof again."
                )
            case .challenge where step.packet.isEmpty:
                requestsText(
                    "Delivery to the old key has stopped. Open the same offer again to sign the challenge."
                )
            case .challenge:
                requestsText(
                    "Return the challenge to this contact. Then open their proof to activate the new key."
                )
            case .proof:
                requestsText(
                    "Send this proof to the contact to finish the change. If you recovered a previous proof, reopen the device to resume the latest offer."
                )
            case .complete:
                requestsText("Proof verified. New requests to this contact use the new key.")
            }
        }

        private func read(_ url: URL) {
            let generation = model.transferGeneration
            reading = true
            Task {
                defer { reading = false }
                let bytes = await Task.detached { try? TransferType.device.read(url) }.value
                guard model.transferGeneration == generation else { return }
                guard let bytes else { failed = true; return }
                pending = .advanceRotation(contact.id, bytes)
            }
        }

        private func perform(_ action: PortableAction) async {
            guard !Task.isCancelled, !model.trust.paused(contact) else { return }
            let reason = String(localized: requestsText("Confirm key change"))
            let result = await model.portable(action, reason: reason)
            guard case .rotation(let value) = result else {
                step = nil
                failed = true
                return
            }
            guard case .deviceKeys(let latest) = await model.readOperation(.deviceKeys) else {
                return
            }
            keys = latest
            step = value
        }
    }
#endif
