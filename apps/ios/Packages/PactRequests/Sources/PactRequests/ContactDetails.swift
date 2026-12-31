// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    extension JournalSnapshot {
        /// An in-person upgrade changes the route but keeps the device identity.
        func history(for contact: SavedContact) -> [JournalRecord] {
            records.filter { $0.fingerprint == contact.fingerprint }
        }

        func rotating(_ contact: SavedContact) -> Bool {
            pausedRelationship == contact.id
                || recoveryTasks.contains {
                    $0.kind == .rotation && $0.relationship == contact.id
                }
        }
    }

    enum DirectoryFilter: CaseIterable {
        case all, ordinary, checksOnly, paused

        var title: LocalizedStringResource {
            switch self {
            case .all: requestsText("All contacts")
            case .ordinary: requestsText("Ordinary requests")
            case .checksOnly: requestsText("Contact checks only")
            case .paused: requestsText("Requests paused")
            }
        }

        func includes(_ contact: SavedContact, trust: ContactTrust, paused: Bool, query: String)
            -> Bool
        {
            let restricted = paused || trust.paused(contact)
            let matches =
                switch self {
                case .all: true
                case .ordinary: !restricted && !trust.limited(contact)
                case .checksOnly: !restricted && trust.limited(contact)
                case .paused: restricted
                }
            guard matches, !query.isEmpty else { return matches }
            let normalized = query.filter { !$0.isWhitespace }.uppercased()
            if normalized.isEmpty { return true }
            return [contact.name, contact.localAlias ?? "", contact.fingerprint].contains {
                $0.filter { !$0.isWhitespace }.uppercased()
                    .range(of: normalized, options: .diacriticInsensitive) != nil
            }
        }
    }

    /// The search field and the access filter of the list.
    struct DirectorySearch: Equatable {
        var query = ""
        var filter = DirectoryFilter.all
    }

    struct FilteredContacts<Row: View>: View {
        let model: SavedInbox
        let snapshot: JournalSnapshot
        @Binding var search: DirectorySearch
        @ViewBuilder var row: (SavedContact) -> Row

        var body: some View {
            if snapshot.contacts.isEmpty {
                if snapshot.hasIdentity {
                    Text(
                        requestsText(
                            "If an update removed your contacts, open “Manage devices and recovery”, then “Recovered data”, to see their names and old decisions. Pair again with each contact that you did not block."
                        )
                    )
                }
            } else {
                Section {
                    SymbolRow(symbol: "magnifyingglass") {
                        TextField(text: $search.query) {
                            Text(requestsText("Name or fingerprint"))
                        }
                        .sensitiveTextEntry()
                        .accessibilityIdentifier("directory.search")
                    }
                    Picker(selection: $search.filter) {
                        ForEach(DirectoryFilter.allCases, id: \.self) { item in
                            Text(item.title).tag(item)
                        }
                    } label: {
                        SymbolRow(symbol: "line.3.horizontal.decrease") {
                            Text(requestsText("Access"))
                        }
                    }
                    .accessibilityIdentifier("directory.access")
                }
                let shown = snapshot.contacts.filter {
                    search.filter.includes(
                        $0,
                        trust: model.trust,
                        paused: snapshot.rotating($0),
                        query: search.query
                    )
                }
                if shown.isEmpty { Text(requestsText("No matching contacts.")) }
                ForEach(shown, content: row)
            }
        }
    }

    /// The biometric key that the contact's phone reports, and the local action that stops the
    /// expectation of it (ADR-054).
    struct BiometricKeySection: View {
        let contact: SavedContact
        let model: SavedInbox
        @State private var asks = false

        var body: some View {
            Section {
                Text(requestsText("This phone reports a biometric key."))
                    .accessibilityIdentifier("contact.biometricKey")
                if contact.biometricKey == .reported {
                    Button(requestsText("Do not expect the biometric key of this phone")) {
                        asks = true
                    }
                    .accessibilityIdentifier("contact.stopExpectingBiometricKey")
                    .confirmationDialog(
                        Text(requestsText("Do not expect the biometric key of this phone")),
                        isPresented: $asks,
                        titleVisibility: .visible
                    ) {
                        Button(
                            requestsText("Do not expect the biometric key of this phone"),
                            role: .destructive
                        ) {
                            Task { await model.update(.stopExpectingBiometricKey(contact.id)) }
                        }
                    } message: {
                        Text(
                            requestsText(
                                "An approval without this key then shows no warning. A new meeting with the contact sets the key again."
                            )
                        )
                    }
                } else {
                    Text(requestsText("You do not expect this key."))
                }
            }
        }
    }

    /// The local name, the access, the actions and the requests of one contact. It closes when the
    /// contact leaves the list.
    struct ContactDetails: View {
        let model: SavedInbox
        let id: Data
        let enlarge: (SavedContact) -> Void
        let revoke: (SavedContact) -> Void
        let close: () -> Void
        @State private var editing = false
        @State private var alias = ""

        private var contact: SavedContact? {
            model.snapshot?.contacts.first { $0.id == id }
        }

        var body: some View {
            List {
                if let failure = model.failure { DirectoryFailure(text: failure) }
                if let contact, let snapshot = model.snapshot { rows(contact, in: snapshot) }
            }
            .tint(Color(uiColor: .label))
            .privacySensitive()
            .navigationTitle(Text(requestsText("Contact details and history")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { LockJournal(model: model) }
            .disabled(!model.canSwitch)
            .modifier(LeavesForFile(arrival: model.arrival, stays: editing, close: close))
            .onChange(of: contact == nil) { _, gone in if gone { close() } }
        }

        @ViewBuilder private func rows(_ contact: SavedContact, in snapshot: JournalSnapshot)
            -> some View
        {
            Section { ContactCard(contact: contact) { enlarge(contact) } }
            if contact.biometricKey != .none {
                BiometricKeySection(contact: contact, model: model)
            }
            Section {
                LabeledContent {
                    Text(access(contact, in: snapshot).title)
                        .foregroundStyle(Color(uiColor: .label))
                } label: {
                    Text(requestsText("Access"))
                }
                if let opens = contact.opensAt { OpensAtNote(opens: opens) }
                if editing {
                    editor(contact)
                } else {
                    Button(requestsText("Edit local name")) {
                        alias = contact.localAlias ?? ""
                        editing = true
                    }
                }
            }
            Section {
                let records = snapshot.history(for: contact)
                if records.isEmpty { Text(requestsText("No requests.")) }
                ForEach(records.indices, id: \.self) { index in record(records[index]) }
            } header: {
                Text(requestsText("History")).foregroundStyle(Color(uiColor: .label))
            }
            Section {
                Button(role: .destructive) {
                    revoke(contact)
                } label: {
                    SymbolRow(symbol: "nosign") { Text(requestsText("Block this device")) }
                        .foregroundStyle(Color(uiColor: .label))
                }
                if let device = snapshot.devices.first(where: { $0.id == contact.id }) {
                    RemoveDevice(model: model, device: device)
                }
            }
        }

        private func access(_ contact: SavedContact, in snapshot: JournalSnapshot)
            -> DirectoryFilter
        {
            if model.trust.paused(contact) || snapshot.rotating(contact) { return .paused }
            return model.trust.limited(contact) ? .checksOnly : .ordinary
        }

        private func record(_ record: JournalRecord) -> some View {
            VStack(alignment: .leading) {
                Text(record.incoming ? requestsText("Incoming") : requestsText("Outgoing"))
                RemoteVerificationLabel(method: record.remote)
                Text(record.status.text(for: record.intent))
                Text(
                    record.created,
                    format: Date.FormatStyle(
                        date: .abbreviated,
                        time: .shortened,
                        locale: .current.latinDigits,
                        calendar: Calendar(identifier: .gregorian)
                    )
                )
                .font(.subheadline)
            }
        }

        @ViewBuilder private func editor(_ contact: SavedContact) -> some View {
            TextField(text: $alias) { Text(requestsText("Local name")) }
                .sensitiveTextEntry()
                .accessibilityIdentifier("directory.alias")
            Text(requestsText("Only you see this name. It cannot verify the device."))
            let valid =
                alias.isEmpty
                || (alias.utf8.count <= 64 && TrialDeviceName.normalized(alias) == alias)
            if !valid {
                Text(
                    requestsText("Use a shorter name, with single spaces and no hidden characters.")
                )
            }
            Button(
                alias.isEmpty ? requestsText("Remove local name") : requestsText("Save local name")
            ) {
                let session = model.transferGeneration
                let value = alias.isEmpty ? nil : alias
                editing = false
                alias = ""
                Task {
                    guard model.transferGeneration == session,
                        model.snapshot?.contacts.contains(contact) == true
                    else { return }
                    await model.update(.setAlias(contact.id, value))
                }
            }
            .disabled(!valid || alias == (contact.localAlias ?? ""))
            Button(requestsText("Cancel"), role: .cancel) {
                alias = ""; editing = false
            }
        }
    }
#endif
