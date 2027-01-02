// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    private struct CircleDecision {
        let command: PortableAction
        let message: LocalizedStringResource
        let detail: String
        let label: LocalizedStringResource
        var destructive = false
    }

    struct CirclePanel: View {
        let model: SavedInbox
        @Environment(\.dismiss) private var dismiss
        @State private var members: [CircleMember] = []
        @State private var peer: CircleMember?
        @State private var pending: CircleDecision?
        @State private var output: TransferFile?
        @State private var document: TransferFile?
        @State private var importing = false
        @State private var reading = false
        @State private var report: CircleReport?
        @State private var failed = false
        @State private var applied = false

        var body: some View {
            NavigationStack {
                List {
                    Text(
                        requestsText(
                            "Include only people who know one another. Each phone must set up its own circle. A missing event cannot prove that a phone is still trusted."
                        )
                    )
                    if model.busy || reading { ProgressView() }
                    if applied {
                        Text(requestsText("The signed revocation was saved on this phone."))
                    }
                    if let peer {
                        updates(peer)
                    }
                    if members.isEmpty && !model.busy && !failed {
                        Text(
                            requestsText(
                                "Pair with a contact in person to send and receive requests."
                            )
                        )
                    }
                    membership
                }
                .disabled(model.busy || reading)
                .readingPane()
                .navigationTitle(Text(requestsText("Trust circle")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { dismiss() }.disabled(model.busy)
                    }
                }
            }
            .privacyCover()
            .interactiveDismissDisabled(model.busy)
            .task { await perform(.circle) }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.device.content]
            ) { result in
                if let url = try? result.get(), let peer { read(url, from: peer) }
            }
            .sheet(isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }))
            {
                if let pending {
                    ConfirmationSheet(
                        title: requestsText("Trust circle"),
                        message: pending.message,
                        detail: pending.detail,
                        action: pending.label,
                        destructive: pending.destructive,
                        identifier: "circle.confirm"
                    ) { Task { await perform(pending.command) } }
                    .privacyCover()
                }
            }
            .alert(Text(DeviceFileFailure.circle.message), isPresented: $failed) {}
        }

        private var membership: some View {
            ForEach(members) { member in
                Section {
                    identity(member)
                    if member.introduced { Text(requestsText("Introduced by a linked phone")) }
                    if member.hasEvent {
                        Text(requestsText("Signed revocation available"))
                    } else if member.blocked {
                        Text(requestsText("Blocked here. No signed revocation."))
                    }
                    if member.member && !member.blocked {
                        Button(requestsText("Exchange updates with the selected phone")) {
                            clear()
                            peer = member
                        }
                    }
                    if member.member || !member.blocked {
                        let label =
                            member.member
                            ? requestsText("Remove from circle") : requestsText("Add to circle")
                        Button(label) {
                            pending = CircleDecision(
                                command: .membership(member.id, !member.member),
                                message: member.member
                                    ? requestsText(
                                        "Stop sharing updates for this device. You cannot add a blocked phone again."
                                    )
                                    : requestsText(
                                        "Allow updates about this device in your circle? An update can disclose who knows whom. Nothing is sent automatically."
                                    ),
                                detail: member.label,
                                label: label,
                                destructive: member.member
                            )
                        }
                    }
                }
            }
        }

        private func identity(_ member: CircleMember) -> some View {
            VStack(alignment: .leading) {
                Text(verbatim: member.name)
                Text(verbatim: member.fingerprint.inValueOrder()).font(.caption.monospaced())
            }
        }

        @ViewBuilder private func updates(_ contact: CircleMember) -> some View {
            Section {
                identity(contact)
                Button(requestsText("Open an update from the selected phone")) { importing = true }
                if let report {
                    Text(
                        requestsText(
                            "The sender asked for a missing revocation. Send an update for the device below if you have its signed event."
                        )
                    )
                    identity(report.subject)
                    Text(
                        report.issued,
                        format: Date.FormatStyle(
                            date: .abbreviated,
                            time: .shortened,
                            locale: .current.latinDigits,
                            calendar: Calendar(identifier: .gregorian)
                        )
                    )
                }
                if let output {
                    Button(requestsText("Share update")) { output.share() }
                    Button(requestsText("Save update")) { document = output }
                }
            } header: {
                Text(requestsText("Exchange with"))
            }
            Section {
                ForEach(members.filter { $0.member && $0.id != contact.id }) { subject in
                    identity(subject)
                    let action =
                        subject.hasEvent
                        ? requestsText("Forward signed revocation")
                        : requestsText("Ask for a revocation")
                    Button(action) {
                        pending = CircleDecision(
                            command: .report(contact.id, subject.id),
                            message: requestsText(
                                "Sign an encrypted update for the phone listed first below, about the phone listed second. Check both fingerprints."
                            ),
                            detail: contact.label + "\n\n" + subject.label,
                            label: action
                        )
                    }
                }
            } header: {
                Text(requestsText("Choose another circle member"))
            }
        }

        private func read(_ url: URL, from sender: CircleMember) {
            let generation = model.transferGeneration
            reading = true
            Task {
                defer { reading = false }
                let bytes = await Task.detached { try? TransferType.device.read(url) }.value
                guard model.transferGeneration == generation, peer?.id == sender.id,
                    !Task.isCancelled
                else { return }
                guard let bytes else { failed = true; return }
                output = nil
                report = nil
                guard
                    case .inspected(let view) = await model.portable(
                        .inspectReport(sender.id, bytes)
                    )
                else {
                    failed = true
                    return
                }
                if view.revocation {
                    pending = CircleDecision(
                        command: .applyReport(sender.id, view.subject.id, bytes),
                        message: requestsText(
                            "Block the phone listed second below, using its own signed revocation? The phone listed first sent you the file. You cannot undo this."
                        ),
                        detail: sender.label + "\n\n" + view.subject.label + "\n"
                            + view.issued.formatted(
                                Date.FormatStyle(
                                    date: .numeric,
                                    time: .shortened,
                                    locale: .current.latinDigits,
                                    calendar: Calendar(identifier: .gregorian)
                                )
                            ),
                        label: requestsText("Verify and block"),
                        destructive: true
                    )
                } else {
                    report = view
                }
            }
        }

        private func clear() {
            output = nil
            report = nil
            peer = nil
            applied = false
        }

        private func perform(_ action: PortableAction) async {
            guard !Task.isCancelled else { return }
            let reason = String(localized: requestsText("Sign a trust update"))
            switch await model.portable(action, reason: reason) {
            case .circle(let list):
                clear()
                members = list
                if case .applyReport = action { applied = true }
            case .report(let data):
                output = TransferFile(data, type: .device)
            default: failed = true
            }
        }
    }

    extension CircleMember {
        fileprivate var label: String { name + "\n" + fingerprint }
    }
#endif
