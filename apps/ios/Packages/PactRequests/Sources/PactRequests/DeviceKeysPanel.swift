// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct DeviceKeysPanel: View {
        let model: SavedInbox
        @State var progress: ReceiveGeneration?
        @State private var confirm = false
        @State private var emergency = false

        var body: some View {
            List {
                if let progress {
                    Section {
                        Text(
                            requestsText("Device key version \(String(progress.generation))")
                        )
                        if progress.overlap {
                            Text(
                                requestsText(
                                    "Pact kept the previous key for up to 24 hours. A restart, a clock error or another change can end this period early. Original deadlines still apply."
                                )
                            )
                        }
                    } footer: {
                        Text(
                            requestsText(
                                "Finish each exchange separately. Send the final proof even if a phone leaves the waiting list."
                            )
                        )
                    }
                    Section {
                        Button(requestsText("Change key for all contacts")) { ask(false) }
                        Button(requestsText("Stop previous keys now"), role: .destructive) {
                            ask(true)
                        }
                    }
                }
                if let failure = model.failure { Text(failure) }
                if model.busy { ProgressView() }
                contacts
            }
            .disabled(model.busy)
            .navigationTitle(Text(requestsText("Change receive key")))
            .navigationBarTitleDisplayMode(.inline)
            .task { await load(.deviceKeys) }
            .confirmationDialog(
                Text(requestsText("Change key for all contacts")),
                isPresented: $confirm
            ) {
                Button(requestsText("Confirm key change"), role: .destructive) {
                    Task { await load(.rotateDevice(emergency: emergency)) }
                }
            } message: {
                Text(
                    emergency
                        ? requestsText(
                            "All contacts will need new key exchanges. Existing requests and saved replies will stop immediately."
                        )
                        : requestsText(
                            "Finish incoming key changes first. Requests pause until you exchange keys with each contact. Another change or an earlier key made for one contact can stop old keys immediately."
                        )
                )
            }
        }

        private var contacts: some View {
            Section {
                ForEach(model.snapshot?.contacts ?? []) { contact in
                    NavigationLink {
                        RotationPanel(model: model, contact: contact)
                    } label: {
                        VStack(alignment: .leading) {
                            Text(verbatim: contact.name)
                            Text(verbatim: contact.fingerprint.inValueOrder()).font(
                                .caption.monospaced()
                            )
                            if model.trust.paused(contact) {
                                Text(TrustStatePresentation.suspended.content.label).font(.headline)
                            } else if progress?.pending.contains(contact.id) == true {
                                Text(requestsText("Key exchange required")).font(.headline)
                            }
                        }
                    }
                }
            }
        }

        private func ask(_ urgent: Bool) {
            emergency = urgent
            confirm = true
        }

        private func load(_ command: PortableAction) async {
            if case .deviceKeys(let value) = await model.portable(command) {
                progress = value
            }
        }
    }
#endif
