// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import SwiftUI

struct VaultJournalView: View {
    let model: VaultModel
    let status: VaultStatus
    @Environment(\.scenePhase) private var phase
    @State private var confirming = false

    var body: some View {
        if let contacts = status.journal {
            Section {
                Text(vaultText("This journal shows local records only. Public exchange is off."))
                if contacts.isEmpty { Text(vaultText("No local contacts.")) }
            }
            ForEach(contacts.indices, id: \.self) { index in
                contact(contacts[index])
            }
        } else {
            preparation
        }
    }

    private var preparation: some View {
        Section {
            Text(
                vaultText(
                    "Prepare a private journal for contact restrictions and request history on this device."
                )
            )
            Text(
                vaultText(
                    "This upgrades the vault to format 3. Older versions of Pact cannot open it. The upgrade cannot be undone."
                )
            )
            if model.operation == .prepareJournal {
                ProgressView { Text(vaultText("Preparing journal")) }
            } else {
                Button(vaultText("Prepare journal")) { confirming = true }
                    .accessibilityIdentifier("vault.prepareJournal")
            }
        } footer: {
            Text(vaultText("The upgrade does not import trial data or enable public exchange."))
        }
        .alert(Text(vaultText("Upgrade this vault?")), isPresented: $confirming) {
            Button(vaultText("Cancel"), role: .cancel) {}
            Button(vaultText("Upgrade vault"), role: .destructive) {
                guard phase == .active, model.status == status else { return }
                model.start(.prepareJournal)
            }
        } message: {
            Text(vaultText("Older versions of Pact will no longer open this vault."))
        }
        .onChange(of: phase) { confirming = false }
    }

    private func contact(_ contact: VaultContact) -> some View {
        Section {
            Text(verbatim: contact.label).font(.headline)
            Text(contact.access.title)
            ForEach(contact.operations.indices.reversed(), id: \.self) { index in
                operation(contact.operations[index])
            }
        }
        .privacySensitive()
    }

    private func operation(_ record: VaultRecord) -> some View {
        DisclosureGroup {
            Text(record.incoming ? vaultText("Received request") : vaultText("Sent request"))
            LabeledContent {
                Text(
                    Date(timeIntervalSince1970: TimeInterval(record.deadline)),
                    format: .dateTime.day().month().year().hour().minute().second()
                )
            } label: {
                Text(vaultText("Deadline"))
            }
        } label: {
            Text(record.phase.title)
        }
    }
}

extension VaultContact.Access {
    var title: LocalizedStringResource {
        switch self {
        case .active: vaultText("Active")
        case .suspended: vaultText("Suspended")
        case .revoked: vaultText("Revoked")
        }
    }
}

extension VaultRecord.Phase {
    var title: LocalizedStringResource {
        switch self {
        case .awaitingReview: vaultText("Awaiting review")
        case .awaitingReply: vaultText("Awaiting reply")
        case .approved: vaultText("Approved")
        case .declined: vaultText("Declined")
        case .cancelled: vaultText("Cancelled")
        case .expired: vaultText("Expired")
        case .invalidated: vaultText("Invalidated by a trust change")
        }
    }
}
