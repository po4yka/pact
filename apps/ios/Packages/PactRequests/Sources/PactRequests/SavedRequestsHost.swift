// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
public import SwiftUI

/// The directory, with the selected inbox in the Requests tab.
public struct SavedRequestsHost: View {
    let model: SavedInbox
    let scanner: PairingScanner
    let openSettings: () -> Void
    let showRequests: (() -> Void)?

    /// The Contacts tab supplies the callback that opens the Requests tab.
    public init(
        model: SavedInbox,
        scanner: PairingScanner,
        openSettings: @escaping () -> Void,
        showRequests: (() -> Void)? = nil
    ) {
        self.model = model
        self.scanner = scanner
        self.openSettings = openSettings
        self.showRequests = showRequests
    }

    /// Shows an explicit unlock action until the user opens the journal.
    public var body: some View {
        Group {
            if let inbox = model.inbox, showRequests == nil {
                RequestsHost(model: inbox, onEndSession: nil, scanner: scanner, directory: model)
                    .id(ObjectIdentifier(inbox))
            } else {
                NavigationStack {
                    DirectoryScreen(model: model, showRequests: showRequests)
                }
            }
        }
        #if DEBUG
            .environment(\.nearbyScanner, scanner)
        #endif
        .fullScreenCover(
            isPresented: Binding(
                get: { model.pairing != nil && showRequests == nil },
                set: { _ in }
            )
        ) {
            if let pairing = model.pairing {
                PairingFlowView(model: pairing, scanner: scanner, onOpenSettings: openSettings)
            }
        }
    }
}

private struct DirectoryScreen: View {
    let model: SavedInbox
    let showRequests: (() -> Void)?
    @State private var revoking: SavedContact?
    @State private var confirmCreate = false
    @State private var confirmClear = false
    @State private var event: String?
    #if DEBUG
        @Environment(\.nearbyScanner) private var scanner
        @State private var circle = false
        @State private var devices = false
        @State private var remote = false
        @State private var archive = false
    #endif

    var body: some View {
        List {
            if model.busy || model.needsRefresh {
                ProgressView()
            } else if let snapshot = model.snapshot {
                #if DEBUG
                    remoteEntry(snapshot)
                    FileActions(directory: model)
                #endif
                contacts(snapshot)
                #if DEBUG
                    directoryActions(snapshot)
                #endif
                history(snapshot)
                lostDevice(snapshot)
                #if DEBUG
                    RequestNotificationSettings()
                    PendingBadgeSetting(model: model)
                    CloudAlertsButton(model: model)
                #endif
                Button(requestsText("Lock")) { model.lock() }
            } else {
                #if DEBUG
                    if model.pending != nil || model.invitation != nil {
                        Text(requestsText("Unlock to review the file."))
                    }
                    if model.invalidFile { Text(requestsText("Could not open the Pact file.")) }
                #endif
                if let failure = model.failure {
                    Text(failure)
                }
                Button(requestsText("Open saved contacts and requests")) {
                    Task { await model.update(.list) }
                }
            }
        }
        .navigationTitle(
            Text(showRequests == nil ? requestsText("Requests") : requestsText("Contacts"))
        )
        .navigationBarTitleDisplayMode(.inline)
        .disabled(!model.canSwitch)
        .task(id: model.needsRefresh && model.canSwitch) {
            guard !Task.isCancelled else { return }
            await model.refreshDirectory()
        }
        .confirmationDialog(
            Text(requestsText("Revoke this device here?")),
            isPresented: Binding(get: { revoking != nil }, set: { if !$0 { revoking = nil } }),
            presenting: revoking
        ) { contact in
            Button(requestsText("Revoke device"), role: .destructive) {
                Task { await model.update(.revoke(contact.id)) }
            }
        } message: { contact in
            Text(verbatim: contact.fingerprint)
            Text(
                requestsText(
                    "Pact will reject new requests and replies from \(contact.name) on this phone."
                )
            )
        }
        .confirmationDialog(
            Text(requestsText("Delete all completed history?")),
            isPresented: $confirmClear
        ) {
            Button(requestsText("Delete completed history"), role: .destructive) {
                Task { await model.update(.clearHistory) }
            }
        }
        .confirmationDialog(
            Text(requestsText("Create a signed revocation for this device?")),
            isPresented: $confirmCreate
        ) {
            Button(requestsText("Create revocation")) {
                Task { await model.update(.createRevocation) }
            }
        } message: {
            Text(
                requestsText(
                    "Anyone with this code can revoke this device. Keep it in a safe place on another device."
                )
            )
        }
        .confirmationDialog(
            Text(requestsText("Apply this signed revocation?")),
            isPresented: Binding(
                get: { event != nil },
                set: { if !$0 { event = nil } }
            ),
            presenting: event
        ) { text in
            Button(requestsText("Verify and revoke"), role: .destructive) {
                Task { await model.apply(text) }
            }
        }
        #if DEBUG
            .sheet(isPresented: $archive) {
                if model.snapshot != nil { ArchivePanel(model: model, showRequests: showRequests) }
            }
            .sheet(isPresented: $circle) {
                if model.snapshot != nil { CirclePanel(model: model) }
            }
            .sheet(
                isPresented: $remote,
                onDismiss: {
                    if model.snapshot != nil { Task { await model.update(.list) } }
                }
            ) {
                if model.snapshot != nil { RemotePanel(model: model) }
            }
            .sheet(isPresented: $devices) {
                if model.snapshot != nil { DevicePanel(model: model) }
            }
        #endif
        .onChange(of: model.snapshot == nil) { _, locked in
            #if DEBUG
                if locked { remote = false; devices = false; archive = false; circle = false }
            #endif
            if locked { event = nil; revoking = nil; confirmCreate = false; confirmClear = false }
        }
    }

    #if DEBUG
        @ViewBuilder private func directoryActions(_ snapshot: JournalSnapshot) -> some View {
            if snapshot.hasIdentity {
                Button(requestsText("Trust circle")) { circle = true }
            }
            Button(requestsText("Link devices")) { devices = true }
            Button(requestsText("Encrypted archive")) { archive = true }
        }
    #endif

    private func contactLabel(_ contact: SavedContact, in snapshot: JournalSnapshot) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(verbatim: contact.name).font(.headline)
            RemoteVerificationLabel(
                method: contact.remote,
                verifiedAt: contact.verifiedAt
            )
            Text(verbatim: contact.fingerprint).font(.caption.monospaced())
                .foregroundStyle(Color(uiColor: .label))
            #if DEBUG
                ContactTrustLabel(contact: contact, trust: model.trust)
                if snapshot.pausedRelationship == contact.id {
                    Text(
                        requestsText(
                            "Requests are paused. Open Link devices → Receive keys and select this phone to finish the exchange."
                        )
                    )
                }
            #endif
            if let open = snapshot.records.first(where: {
                $0.relationship == contact.id
                    && ($0.status == .pending || $0.status == .reviewing)
            }) {
                Text(open.status.text(for: open.intent))
            }
        }
    }

    @ViewBuilder private func contactRow(_ contact: SavedContact, in snapshot: JournalSnapshot)
        -> some View
    {
        #if DEBUG
            if model.trust.paused(contact) {
                contactLabel(contact, in: snapshot)
            } else {
                openContact(contact, in: snapshot)
            }
        #else
            openContact(contact, in: snapshot)
        #endif
    }

    private func openContact(_ contact: SavedContact, in snapshot: JournalSnapshot) -> some View {
        Button {
            Task {
                await model.update(.select(contact.id))
                if model.inbox != nil { showRequests?() }
            }
        } label: {
            contactLabel(contact, in: snapshot)
        }
    }

    private func contacts(_ snapshot: JournalSnapshot) -> some View {
        Section {
            ForEach(snapshot.contacts) { contact in
                contactRow(contact, in: snapshot)
                    .swipeActions {
                        Button(requestsText("Revoke device"), role: .destructive) {
                            revoking = contact
                        }
                    }
                    .accessibilityAction(named: Text(requestsText("Revoke device"))) {
                        revoking = contact
                    }
            }
            Button(requestsText("Pair with a contact")) {
                showRequests?()
                Task { await model.update(.pair) }
            }
        } header: {
            Text(requestsText("Contacts"))
        } footer: {
            Text(
                requestsText("Select a device to open its requests. Swipe left to revoke it here.")
            )
        }
    }

    @ViewBuilder private func history(_ snapshot: JournalSnapshot) -> some View {
        if !snapshot.records.isEmpty {
            Section {
                ForEach(snapshot.records.indices, id: \.self) { index in
                    let record = snapshot.records[index]
                    DisclosureGroup {
                        Text(record.incoming ? requestsText("Incoming") : requestsText("Outgoing"))
                        RemoteVerificationLabel(method: record.remote)
                        if let claim = record.payment {
                            PaymentTermsRows(claim: claim)
                        }
                        #if DEBUG
                            if let extra = record.extra { ActionTermsRows(terms: extra) }
                        #endif
                    } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(verbatim: record.device).font(.headline)
                            Text(verbatim: record.fingerprint).font(.caption.monospaced())
                            if let intent = record.status.title(for: record.intent) {
                                Text(intent)
                            }
                            Text(record.status.text(for: record.intent))
                            Text(
                                record.created,
                                format: Date.FormatStyle(date: .abbreviated, time: .shortened)
                            )
                            .font(.subheadline).monospacedDigit()
                        }
                    }
                }
                Button(requestsText("Delete completed history"), role: .destructive) {
                    confirmClear = true
                }
            } header: {
                Text(requestsText("History"))
            }
        }
    }

    private func lostDevice(_ snapshot: JournalSnapshot) -> some View {
        Section {
            if let data = snapshot.revocation {
                #if DEBUG
                    RevocationFile(data: data)
                    EmergencyExport(model: model, event: data)
                #endif
                Button(requestsText("Save revocation elsewhere")) {
                    SharePresenter.present(RevocationText.encode(data))
                }
            } else if snapshot.hasIdentity {
                Button(requestsText("Create a revocation for this device")) { confirmCreate = true }
            }
            #if DEBUG
                RecoveryGuide()
                if let scanner { EmergencyRecovery(scanner: scanner) }
            #endif
            if model.invalidEvent {
                Text(requestsText("This is not a Pact revocation code."))
            }
            Text(requestsText("Paste a signed revocation for a lost device."))
            PasteButton(payloadType: String.self) { values in
                let text = values.first
                Task { @MainActor in
                    if let text, RevocationText.decode(text) != nil {
                        event = text
                    } else {
                        await model.apply(nil)
                    }
                }
            }
        } header: {
            Text(requestsText("Lost device"))
        }
    }
}

#if DEBUG
    extension DirectoryScreen {
        private func remoteEntry(_ snapshot: JournalSnapshot) -> some View {
            Button {
                remote = true
            } label: {
                if model.invitation != nil {
                    Text(requestsText("Review received file"))
                } else if !snapshot.remoteStage.isEmpty {
                    VStack(alignment: .leading) {
                        Text(requestsText("Continue exchange"))
                        Text(RemoteStep(snapshot.remoteStage).title).font(.caption)
                    }
                } else {
                    Text(requestsText("Add a contact remotely"))
                }
            }
        }
    }
#endif

extension JournalRecord.Status {
    func title(for intent: ApprovalIntent) -> LocalizedStringResource? {
        self == .revoked && intent == .contactCheck ? nil : intent.title
    }

    func text(for intent: ApprovalIntent) -> LocalizedStringResource {
        switch self {
        case .pending: requestsText("Waiting for an answer")
        case .reviewing: requestsText("Needs review")
        case .approved: requestsText("Approved")
        case .declined: requestsText("Declined")
        case .cancelled: requestsText("Cancelled")
        case .expired: requestsText("Expired")
        case .revoked:
            intent == .contactCheck
                ? requestsText("Device revoked")
                : requestsText("Request cancelled because the contact’s device was revoked.")
        case .invalid: requestsText("Invalid reply")
        }
    }
}

struct RemoteVerificationLabel: View {
    let method: String?
    var verifiedAt: Date?

    var body: some View {
        if let method {
            Text(requestsText("Remote · Contact checks only"))
            Text(verbatim: method)
            if let verifiedAt { Text(verifiedAt, format: .dateTime) }
        }
    }
}
