// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    extension TrustEvent.Permission {
        var title: LocalizedStringResource {
            switch self {
            case .linked: requestsText("Device link")
            case .checks: requestsText("Contact checks only")
            case .full: requestsText("Allow requests on existing pairings")
            case .revoked: requestsText("Revoke linked phone")
            }
        }

        var question: LocalizedStringResource {
            switch self {
            case .linked: requestsText("Link these phones?")
            case .checks: requestsText("Limit the linked phone to contact checks?")
            case .full: requestsText("Allow requests from the linked phone?")
            case .revoked: requestsText("Revoke the linked phone permanently?")
            }
        }
    }

    extension TrustHistory {
        var assessment: LocalizedStringResource {
            switch status {
            case .current: requestsText("Consistent with the updates on this phone")
            case .older: requestsText("Older update. The saved version takes precedence.")
            case .missing:
                requestsText("Updates missing. Ask for version \(String(version + 1)).")
            case .conflict: requestsText("Conflicting updates. Stop and check with the owner.")
            case .rollback: requestsText("Possible rollback. Stop and check with the owner.")
            case .blocked: requestsText("Device link blocked")
            }
        }

        var participants: String {
            primaryName + "\n" + primaryID + "\n\n" + secondaryName + "\n" + secondaryID
        }

        var availableChanges: [TrustEvent.Permission] {
            guard canManage else { return [] }
            if revocationOnly { return [.revoked] }
            return [TrustEvent.Permission.checks, .full, .revoked].filter { $0 != applied }
        }

        func queuedEvents(in records: [TrustHistory]) -> [TrustEvent] {
            let stored = records.first {
                $0.primaryID == primaryID && $0.secondaryID == secondaryID
            }
            return events.dropLast().filter { $0.version > (stored?.version ?? 2) }
        }

        var applied: TrustEvent.Permission? { events.first { $0.version == version }?.permission }
    }

    private struct TrustChoice: Identifiable {
        let id = UUID()
        let record: TrustHistory
        let permission: TrustEvent.Permission
    }

    struct TrustPanel: View {
        let model: SavedInbox
        @State private var records: [TrustHistory] = []
        @State private var change: TrustChoice?
        @State private var importing = false
        @State private var reading = false
        @State private var preview: TrustHistory?
        @State private var failed = false
        @State private var document: TransferFile?
        @State private var saved: TrustHistory?

        var body: some View {
            List {
                Section {
                    Button(requestsText("Open a trust update")) { importing = true }
                    if let saved { Text(saved.assessment) }
                    if failed {
                        Text(requestsText("Check the file and accept the signed link first."))
                    }
                    if !failed, let failure = model.failure { Text(failure) }
                    if model.busy || reading { ProgressView() }
                } footer: {
                    Text(
                        requestsText(
                            "Updates travel by file. Send them only to contacts who know both phones. Each recipient must first open version 2, the signed device link. An offline phone can miss later changes."
                        )
                    )
                }
                ForEach(records.indices, id: \.self) { index in
                    history(records[index])
                }
            }
            .disabled(model.busy || reading)
            .navigationTitle(Text(requestsText("Trust history and permissions")))
            .navigationBarTitleDisplayMode(.inline)
            .task { await reload() }
            .modifier(TransferExport(document: $document))
            .fileImporter(
                isPresented: $importing,
                allowedContentTypes: [TransferType.device.content]
            ) { result in
                guard let url = try? result.get() else { failed = true; return }
                read(url)
            }
            .sheet(item: $change) { choice in
                confirmation(choice)
            }
            .sheet(isPresented: Binding(get: { preview != nil }, set: { if !$0 { preview = nil } }))
            {
                if let preview, let event = preview.events.last {
                    confirmation(preview, event)
                }
            }
        }

        private func confirmation(_ choice: TrustChoice) -> some View {
            ConfirmationSheet(
                title: choice.permission.question,
                message: requestsText(
                    "This affects the linked phone and can close open requests. Revocation is permanent. Send the signed update only to contacts who know both phones."
                ),
                detail: choice.record.participants,
                action: choice.permission.title,
                destructive: true,
                identifier: "trust.change"
            ) {
                Task {
                    saved = nil
                    let record = choice.record
                    let action = PortableAction.changeTrust(
                        record.primaryID,
                        record.secondaryID,
                        choice.permission
                    )
                    if case .signedTrust = await model.portable(
                        action,
                        reason: String(localized: choice.permission.title)
                    ) {
                        await reload()
                        saved = records.first {
                            $0.primaryID == record.primaryID && $0.secondaryID == record.secondaryID
                        }
                    }
                }
            }.privacyCover()
        }

        private func history(_ record: TrustHistory) -> some View {
            Section {
                Text(verbatim: record.participants.inValueOrder()).font(.callout.monospaced())
                Text(record.assessment)
                if record.localSecondary {
                    Text(requestsText("This policy applies to this phone."))
                }
                Text(requestsText("Last consecutive version \(String(record.version))"))
                ForEach(record.availableChanges, id: \.rawValue) { value in
                    Button(value.title, role: value == .revoked ? .destructive : nil) {
                        change = TrustChoice(record: record, permission: value)
                    }
                }
                ForEach(record.events.indices, id: \.self) { index in
                    let event = record.events[index]
                    let label = VStack(alignment: .leading) {
                        Text(requestsText("Version \(String(event.version))"))
                        Text(event.permission.title)
                    }
                    if event.packet.isEmpty {
                        label
                    } else {
                        DisclosureGroup {
                            let file = TransferFile(event.packet, type: .device)
                            Button(requestsText("Save trust update")) { document = file }
                            Button(requestsText("Share trust update")) { file.share() }
                        } label: {
                            label
                        }
                    }
                }
            } header: {
                Text(requestsText("Primary and linked phone"))
            }
        }

        private func confirmation(_ record: TrustHistory, _ event: TrustEvent) -> some View {
            let details = record.queuedEvents(in: records).map {
                String($0.version) + " · " + String(localized: $0.permission.title)
            }
            let lines =
                [
                    record.participants, String(localized: record.assessment),
                    String(
                        localized: requestsText("Incoming version \(String(event.version))")
                    ),
                    String(localized: event.permission.title),
                ] + details
            return ConfirmationSheet(
                title: event.permission.question,
                message: requestsText(
                    "Check both IDs and the change to the linked phone. Filling a gap can activate later saved updates listed below. Open requests may close."
                ),
                detail: lines.joined(separator: "\n\n"),
                action: requestsText("Apply signed update"),
                destructive: true,
                identifier: "trust.apply"
            ) {
                Task {
                    if case .trustChange(let value) = await model.portable(
                        .applyTrust(event.packet)
                    ) {
                        saved = value
                        await reload()
                    }
                }
            }.privacyCover()
        }

        private func read(_ url: URL) {
            reading = true
            saved = nil
            failed = false
            let generation = model.transferGeneration
            Task {
                defer { reading = false }
                let bytes = await Task.detached { try? TransferType.device.read(url) }.value
                guard model.transferGeneration == generation else { return }
                guard let bytes, bytes.count <= 32768,
                    case .trustChange(let value) = await model.portable(.inspectTrust(bytes))
                else { failed = true; return }
                preview = value
            }
        }

        private func reload() async {
            guard !Task.isCancelled,
                case .trustHistory(let values) = await model.portable(.trustHistory)
            else { return }
            records = values
        }
    }
#endif
