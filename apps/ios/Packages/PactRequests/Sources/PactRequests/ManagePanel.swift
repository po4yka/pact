// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// The tools for the phones of the user and for a lost phone. A new phone has no identity, thus
    /// it shows only the tools that work before the first pairing.
    struct ManagePanel: View {
        let model: SavedInbox
        let openDevices: () -> Void
        let openCircle: () -> Void
        let openArchive: () -> Void
        let close: () -> Void
        @State private var route: DirectoryRoute?
        @Environment(\.nearbyScanner) private var scanner

        var body: some View {
            List {
                if let snapshot = model.snapshot {
                    if let failure = model.failure { DirectoryFailure(text: failure) }
                    if snapshot.hasIdentity {
                        phones(snapshot)
                        contacts(snapshot)
                    }
                    Section {
                        DirectoryRow(
                            title: requestsText("Encrypted archive"),
                            symbol: "archivebox",
                            details: [
                                requestsText(
                                    "Contacts, history and settings. Signing keys are not included."
                                )
                            ],
                            action: openArchive
                        )
                        .accessibilityIdentifier("manage.archive")
                    }
                    if let scanner { emergencyCopy(scanner) }
                    Section {
                        DirectoryRow(title: requestsText("Notifications"), symbol: "bell") {
                            route = .notifications
                        }
                        .accessibilityIdentifier("manage.notifications")
                    }
                }
            }
            .tint(Color(uiColor: .label))
            .navigationTitle(Text(requestsText("Manage devices and recovery")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { LockJournal(model: model) }
            .disabled(!model.canSwitch)
            .modifier(DirectoryRoutes(model: model, route: $route))
            .modifier(LeavesForFile(arrival: model.arrival, stays: route != nil, close: close))
        }

        private func phones(_ snapshot: JournalSnapshot) -> some View {
            Section {
                DirectoryRow(
                    title: requestsText("Link my devices"),
                    symbol: "link",
                    details: [requestsText("Connect two phones that you own.")],
                    action: openDevices
                )
                .accessibilityIdentifier("manage.devices")
                DirectoryRow(
                    title: requestsText("Trust history and permissions"),
                    symbol: "person.badge.shield.checkmark",
                    details: [
                        requestsText(
                            "Limit or revoke a linked phone. Check updates from contacts."
                        )
                    ]
                ) { route = .trust }
                .accessibilityIdentifier("manage.trust")
                if !snapshot.contacts.isEmpty {
                    DirectoryRow(
                        title: requestsText("Receive keys"),
                        symbol: "key",
                        details: [requestsText("Confirm the new key with every contact.")]
                    ) { route = .receiveKeys }
                    .accessibilityIdentifier("manage.keys")
                }
            } header: {
                header(requestsText("My phones"))
            }
        }

        private func contacts(_ snapshot: JournalSnapshot) -> some View {
            Section {
                if snapshot.contacts.contains(where: { $0.remote == nil }) {
                    DirectoryRow(
                        title: requestsText("Introduce a linked phone"),
                        symbol: "person.badge.plus",
                        details: [
                            requestsText("Introduce your linked phone or answer an introduction.")
                        ]
                    ) { route = .introduction }
                    .accessibilityIdentifier("manage.introduction")
                }
                DirectoryRow(
                    title: requestsText("Trust circle"),
                    symbol: "person.3",
                    details: [
                        requestsText(
                            "Exchange signed revocations with people who know one another."
                        )
                    ],
                    action: openCircle
                )
                .accessibilityIdentifier("manage.circle")
            } header: {
                header(requestsText("My contacts"))
            }
        }

        private func emergencyCopy(_ scanner: PairingScanner) -> some View {
            Section {
                EmergencyRecovery(scanner: scanner)
            } header: {
                header(requestsText("Printed emergency copy"))
            } footer: {
                Text(
                    requestsText(
                        "Check a printed copy or report a lost phone. Scanning does not revoke a device."
                    )
                )
                .foregroundStyle(Color(uiColor: .label))
            }
        }

        private func header(_ title: LocalizedStringResource) -> some View {
            Text(title).foregroundStyle(Color(uiColor: .label))
        }
    }
#endif
