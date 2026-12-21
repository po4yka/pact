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

extension DirectoryScreen {
    private var unlockButton: some View {
        let check = model.checkHistoryAfterUnlock
        let reference = model.historyRef
        return Button(
            check
                ? requestsText("Unlock and check history")
                : requestsText("Open saved contacts and requests")
        ) {
            Task {
                await model.update(.list)
                if check, model.snapshot != nil, model.inbox == nil {
                    lookup = HistoryLookup(reference: reference)
                    history = true
                }
            }
        }
    }
}

private struct DirectoryScreen: View {
    let model: SavedInbox
    let showRequests: (() -> Void)?
    @State private var revoking: SavedContact?
    @State private var confirmCreate = false
    @State private var history = false
    @State private var lookup: HistoryLookup?
    @State private var notifications = false
    @State private var preview: RevocationPreview?
    #if DEBUG
        @Environment(\.nearbyScanner) private var scanner
        @State private var circle = false
        @State private var devices = false
        @State private var remote = false
        @State private var archive = false
    #endif

    var body: some View {
        List {
            if (model.busy && model.snapshot == nil) || model.needsRefresh {
                ProgressView()
            } else if let snapshot = model.snapshot {
                #if DEBUG
                    if model.pending != nil || model.readingFile || model.invalidFile {
                        FileActions(directory: model)
                    }
                #endif
                if snapshot.contacts.isEmpty { PhoneLossGuide(trial: true) }
                contactActions(snapshot)
                #if DEBUG
                    savedContacts(snapshot)
                #else
                    ForEach(snapshot.contacts) { contact in contactSection(contact, in: snapshot) }
                #endif
                #if DEBUG
                    if model.pending == nil && !model.readingFile && !model.invalidFile {
                        FileActions(directory: model)
                    }
                    directoryActions(snapshot)
                #endif
                lostDevice(snapshot)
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
                unlockButton
            }
        }
        .navigationTitle(
            Text(showRequests == nil ? requestsText("Requests") : requestsText("Contacts"))
        )
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { LockJournal(model: model) }
        .disabled(!model.canSwitch)
        .navigationDestination(isPresented: $history) {
            RequestHistory(model: model, lookup: lookup)
        }
        #if DEBUG
            .navigationDestination(isPresented: $notifications) {
                List {
                    if model.snapshot != nil {
                        RequestNotificationSettings()
                        PendingBadgeSetting(model: model)
                        CloudAlertsButton(model: model)
                    }
                }
                .navigationTitle(Text(requestsText("Notifications")))
                .toolbar { LockJournal(model: model) }
                .disabled(!model.canSwitch)
            }
        #endif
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
        .modifier(RevocationConfirmation(model: model, preview: $preview))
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
            if locked {
                revoking = nil; confirmCreate = false; history = false; lookup = nil;
                notifications = false
            }
        }
    }

    private func contactActions(_ snapshot: JournalSnapshot) -> some View {
        Section {
            Button {
                lookup = nil
                history = true
            } label: {
                Label {
                    Text(requestsText("History"))
                } icon: {
                    Image(systemName: "clock.arrow.circlepath")
                }
                .badge(snapshot.records.count)
            }
            .accessibilityIdentifier("directory.history")
            Button(requestsText("Pair with a contact")) {
                showRequests?()
                Task { await model.update(.pair) }
            }
            #if DEBUG
                remoteEntry(snapshot)
                Text(requestsText("Contact checks only until you meet in person.")).font(
                    .subheadline
                )
            #endif
        }
    }

    #if DEBUG
        @ViewBuilder private func savedContacts(_ snapshot: JournalSnapshot) -> some View {
            RecoveryCenter(
                model: model,
                snapshot: snapshot,
                showRequests: showRequests,
                openRemote: { remote = true },
                openDevices: { devices = true }
            )
            FilteredContacts(model: model, snapshot: snapshot) { contact in
                contactSection(contact, in: snapshot)
            }
        }

        @ViewBuilder private func directoryActions(_ snapshot: JournalSnapshot) -> some View {
            Section {
                if snapshot.hasIdentity {
                    Button(requestsText("Trust circle")) { circle = true }
                }
                Button(requestsText("Link devices")) { devices = true }
                Button(requestsText("Encrypted archive")) { archive = true }
                Button(requestsText("Notifications")) { notifications = true }
            } header: {
                Text(requestsText("Devices and settings"))
            }
        }
    #endif

    private func contactLabel(_ contact: SavedContact, in snapshot: JournalSnapshot) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            if let alias = contact.localAlias {
                Text(requestsText("Local name")).font(.subheadline)
                Text(verbatim: alias).font(.headline)
            }
            DeviceIdentity(name: contact.name, fingerprint: contact.fingerprint)
            RemoteVerificationLabel(
                method: contact.remote,
                verifiedAt: contact.verifiedAt
            )
            #if DEBUG
                ContactTrustLabel(contact: contact, trust: model.trust)
                if snapshot.rotating(contact) {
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
            if model.trust.paused(contact) || snapshot.rotating(contact) {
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
                if model.inbox?.selectedContact?.id == contact.id { showRequests?() }
            }
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                contactLabel(contact, in: snapshot)
                    .foregroundStyle(Color(uiColor: .label))
                Label {
                    Text(requestsText("Open requests"))
                } icon: {
                    Image(systemName: "arrow.forward.circle")
                }
                .font(.headline)
            }
        }
        .accessibilityIdentifier("directory.openContact")
    }

    private func contactSection(_ contact: SavedContact, in snapshot: JournalSnapshot) -> some View
    {
        Section {
            contactRow(contact, in: snapshot)
            #if DEBUG
                ContactDetails(contact: contact, model: model, snapshot: snapshot) {
                    revoking = contact
                }
            #else
                DisclosureGroup {
                    Button(requestsText("Revoke device"), role: .destructive) { revoking = contact }
                } label: {
                    Text(requestsText("Contact details and history"))
                }
            #endif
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
                if !snapshot.contacts.isEmpty { PhoneLossGuide(trial: true) }
                if let scanner { EmergencyRecovery(scanner: scanner) }
            #endif
            if model.invalidEvent {
                Text(requestsText("This is not a Pact revocation code."))
            }
            Text(requestsText("Paste a signed revocation for a lost device."))
            PasteButton(payloadType: String.self) { values in
                let text = values.first
                Task { @MainActor in
                    preview = await model.previewRevocation(text.flatMap(RevocationText.decode))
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
