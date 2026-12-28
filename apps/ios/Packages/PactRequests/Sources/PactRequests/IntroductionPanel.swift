// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    enum IntroductionStep: Int {
        case consentRequest = 1
        case consent = 2
        case disclosure = 3
        case offer = 4
        case forwardedOffer = 5
        case challenge = 6
        case proof = 7
        case acknowledgement = 8
        case complete = 9

        var confirmation: LocalizedStringResource? {
            switch self {
            case .consentRequest: requestsText("Allow card sharing")
            case .consent: requestsText("Share device card")
            case .disclosure: requestsText("Start key check")
            case .offer: requestsText("Forward signed offer")
            case .forwardedOffer: requestsText("Check linked phone")
            case .challenge: requestsText("Answer key check")
            case .proof, .acknowledgement: requestsText("Add this device")
            case .complete: nil
            }
        }

        var question: LocalizedStringResource? {
            switch self {
            case .consentRequest:
                requestsText(
                    "Allow the primary phone to share your device card with this linked phone? The card includes your name, device ID and public keys."
                )
            case .consent:
                requestsText(
                    "The contact agreed. Share only this contact’s card with your linked phone?"
                )
            case .disclosure:
                requestsText(
                    "Accept the contact introduced by your primary phone and start a direct key check? You have not met in person through this process."
                )
            case .offer: requestsText("Send your linked phone’s signed offer to this contact?")
            case .forwardedOffer:
                requestsText(
                    "Start a direct key check with this linked phone? The primary phone cannot answer for it."
                )
            case .challenge:
                requestsText("Answer this contact’s key check and ask them to confirm their key?")
            case .proof, .acknowledgement:
                requestsText(
                    "Add this device after direct key confirmation? This introduction does not include an in-person comparison."
                )
            case .complete: nil
            }
        }

        var destination: LocalizedStringResource? {
            switch self {
            case .consentRequest, .forwardedOffer, .proof:
                requestsText("Send this file to the contact shown below.")
            case .consent, .offer: requestsText("Send this file to the primary phone.")
            case .disclosure, .challenge: requestsText("Send this file to the linked phone.")
            case .acknowledgement:
                requestsText(
                    "Contact added. Send this last file to the linked phone to finish its check."
                )
            case .complete: nil
            }
        }
    }

    private struct IntroductionReview {
        let action: PortableAction
        let question: LocalizedStringResource
        let peer: String?
        let confirmation: LocalizedStringResource
    }

    struct IntroductionPanel: View {
        let model: SavedInbox
        @State private var selected: SavedContact?
        @State private var pending: IntroductionReview?
        @State private var output: ContactIntroduction?
        @State private var document: TransferFile?
        @State private var importing = false
        @State private var reading = false
        @State private var failed = false
        @State private var empty = false

        var body: some View {
            List {
                if let snapshot = model.snapshot {
                    Section {
                        Text(
                            requestsText(
                                "On the primary phone, select the linked phone. On the other two phones, select the primary phone. Exchange the files within five minutes. Check each fingerprint. Resume opens the saved introduction even if you selected a different phone. Check the recipient before sharing."
                            )
                        )
                    }
                    phones(snapshot.contacts)
                    operations
                    if let output { delivery(output) }
                    if empty {
                        Text(
                            requestsText(
                                "No current introduction. Start again if five minutes have passed."
                            )
                        )
                    }
                    if let selected, snapshot.contacts.count > 1 {
                        selection(snapshot.contacts, linked: selected)
                    }
                }
                if reading || model.busy { ProgressView() }
            }
            .navigationTitle(Text(requestsText("Introduce a linked phone")))
            .disabled(reading || model.busy)
            .onChange(of: model.snapshot?.contacts) { _, contacts in
                guard let selected, contacts?.contains(selected) != true else { return }
                self.selected = nil
                pending = nil
                output = nil
            }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.device.content]
            ) { result in
                if let url = try? result.get(), let selected { read(url, from: selected) }
            }
            .sheet(isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }))
            {
                if let pending { confirmation(pending) }
            }
            .alert(Text(DeviceFileFailure.introduction.message), isPresented: $failed) {}
        }

        private func phones(_ contacts: [SavedContact]) -> some View {
            Section {
                PhoneChoice(contacts: contacts, selected: selected) {
                    selected = $0
                    output = nil
                    empty = false
                }
            } header: {
                Text(requestsText("Select a phone"))
            }
        }

        private var operations: some View {
            Section {
                if selected != nil {
                    Button(requestsText("Open introduction file")) { importing = true }
                }
                Button(requestsText("Resume introduction")) {
                    Task { await perform(.currentIntroduction) }
                }
                Button(requestsText("End introduction"), role: .destructive) {
                    pending = IntroductionReview(
                        action: .cancelIntroduction,
                        question: requestsText(
                            "Discard the current exchange and its saved file? Contacts already added will remain."
                        ),
                        peer: nil,
                        confirmation: requestsText("End introduction")
                    )
                }
            }
        }

        private func label(_ device: SavedContact) -> String {
            device.name + "\n" + device.fingerprint
        }

        private func selection(_ contacts: [SavedContact], linked: SavedContact)
            -> some View
        {
            Section {
                ForEach(contacts.filter { $0.id != linked.id }) { peer in
                    Button {
                        pending = IntroductionReview(
                            action: .introduceContact(linked.id, peer.id),
                            question: requestsText(
                                "Ask this contact to share their device card with the linked phone? The contact will see the link between your phones."
                            ),
                            peer: label(peer),
                            confirmation: requestsText("Ask for consent")
                        )
                    } label: {
                        Text(verbatim: label(peer).inValueOrder()).font(.body.monospaced())
                    }
                }
            } header: {
                Text(requestsText("Primary phone · Choose a contact"))
            }
        }

        private func confirmation(_ review: IntroductionReview) -> some View {
            ConfirmationSheet(
                title: requestsText("Introduce a linked phone"),
                message: review.question,
                detail: review.peer.map { peer in
                    [selected.map(label), peer].compactMap(\.self).joined(separator: "\n\n")
                },
                action: review.confirmation,
                destructive: review.peer == nil,
                identifier: "introduction.confirm"
            ) {
                Task { await perform(review.action) }
            }
            .privacyCover()
        }

        @ViewBuilder private func delivery(_ value: ContactIntroduction) -> some View {
            let step = IntroductionStep(rawValue: value.step)
            if step == .complete, value.packet.isEmpty {
                Text(requestsText("Contact added after direct key confirmation."))
            } else if let target = step?.destination, !value.packet.isEmpty {
                Section {
                    Text(target)
                    Text(verbatim: (value.peerName + "\n" + value.peerID).inValueOrder()).font(
                        .body.monospaced()
                    )
                    Button(requestsText("Save introduction file")) {
                        Task { await deliver(value, share: false) }
                    }
                    Button(requestsText("Share introduction file")) {
                        Task { await deliver(value, share: true) }
                    }
                }
            }
        }

        private func deliver(_ value: ContactIntroduction, share: Bool) async {
            guard case .introduction(let current?) = await model.portable(.currentIntroduction),
                current.packet == value.packet, !current.packet.isEmpty
            else { failed = true; output = nil; return }
            let file = TransferFile(current.packet, type: .device)
            if share { file.share() } else { document = file }
        }

        private func read(_ url: URL, from contact: SavedContact) {
            let generation = model.transferGeneration
            reading = true
            output = nil
            empty = false
            Task {
                defer { reading = false }
                let bytes = await Task.detached { try? TransferType.device.read(url) }.value
                guard model.transferGeneration == generation else { return }
                guard let bytes,
                    case .introduction(let preview?) = await model.portable(
                        .previewIntroduction(contact.id, bytes)
                    ),
                    let step = IntroductionStep(rawValue: preview.step),
                    let question = step.question, let confirmation = step.confirmation
                else { failed = true; return }
                pending = IntroductionReview(
                    action: .advanceIntroduction(contact.id, bytes),
                    question: question,
                    peer: preview.peerName + "\n" + preview.peerID,
                    confirmation: confirmation
                )
            }
        }

        private func perform(_ action: PortableAction) async {
            guard !Task.isCancelled else { return }
            output = nil
            empty = false
            let reason = String(localized: requestsText("Confirm step"))
            guard case .introduction(let value) = await model.portable(action, reason: reason)
            else { failed = true; return }
            output = value
            if case .currentIntroduction = action { empty = value == nil }
        }
    }
#endif
