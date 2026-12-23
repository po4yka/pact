// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import SwiftUI

struct VaultJournalView: View {
    let model: VaultModel
    let status: VaultStatus
    @Environment(\.scenePhase) private var phase
    @State private var confirming = false

    var body: some View {
        if let contacts = status.journal {
            Section {
                Text(
                    vaultText(
                        "This vault uses the current format. The journal shows only local records. Exchange is off in the release version."
                    )
                )
                if contacts.isEmpty { Text(vaultText("No local contacts.")) }
            }
            if let capacity = status.capacity {
                JournalUsage(model: model, status: status, capacity: capacity)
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
                    "This vault uses an earlier format. Upgrade it to use the journal. After the upgrade, older versions of Pact cannot open it. You cannot undo the upgrade."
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
            Text(vaultText("A local name does not verify this contact.")).font(.subheadline)
            Text(contact.access.title)
            if !contact.trustHistory.isEmpty {
                DisclosureGroup {
                    ForEach(contact.trustHistory.indices, id: \.self) { index in
                        Text(contact.trustHistory[index].title)
                    }
                } label: {
                    Text(vaultText("Access history"))
                }
            }
            ForEach(contact.operations.indices.reversed(), id: \.self) { index in
                operation(contact.operations[index])
            }
        }
        .privacySensitive()
    }

    private func operation(_ record: VaultRecord) -> some View {
        DisclosureGroup {
            if let guidance = record.next.guidance { Text(guidance) }
            if record.bodiesRemoved { Text(vaultText("Request and reply data deleted.")) }
            Text(record.incoming ? vaultText("Received request") : vaultText("Sent request"))
            LabeledContent {
                Text(
                    Date(timeIntervalSince1970: TimeInterval(record.deadline)),
                    format: Date.FormatStyle(
                        date: .abbreviated,
                        time: .shortened,
                        locale: .current.latinDigits,
                        calendar: Calendar(identifier: .gregorian)
                    )
                )
            } label: {
                Text(vaultText("Deadline"))
            }
            if record.next == .review || record.next == .waitForReply
                || record.next == .retryDelivery
            {
                Text(
                    vaultText(
                        "A restart or a clock change can close the time window early. Reopen the vault to check the current state."
                    )
                )
                .font(.subheadline)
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
        case .cancelled: vaultText("Canceled")
        case .expired: vaultText("Expired")
        case .invalidated: vaultText("Invalidated by a trust change")
        }
    }
}

extension VaultRecord.Next {
    var guidance: LocalizedStringResource? {
        switch self {
        case .review: vaultText("A new review is required. No answer has been saved.")
        case .waitForReply: vaultText("Wait for an answer. Do not repeat the request.")
        case .retryDelivery:
            vaultText("An answer is saved. Do not sign again. You cannot send it from this screen.")
        case .inspect: vaultText("Check the saved result.")
        case .none: nil
        case .reopenVault: vaultText("Lock and reopen the vault to check the saved state.")
        case .resolveTrust: vaultText("Resolve the access restriction before a new request.")
        }
    }
}

private struct JournalUsage: View {
    let model: VaultModel
    let status: VaultStatus
    let capacity: VaultCapacity
    @Environment(\.locale) private var locale
    @State private var cleaning = false
    @Environment(\.scenePhase) private var phase

    var body: some View {
        Section {
            if capacity.nearLimit {
                Text(vaultText("The journal is almost full. A new entry may not fit."))
                    .font(.headline)
            }
            count(vaultText("Records"), capacity.events, capacity.eventLimit)
            count(vaultText("Storage, bytes"), capacity.bytes, capacity.byteLimit)
            count(vaultText("Records kept for replies and revocations"), capacity.reservedEvents)
            count(vaultText("Bytes kept for replies and revocations"), capacity.reservedBytes)
            count(vaultText("Days after deadline before automatic cleanup"), capacity.retentionDays)
            count(vaultText("Bytes eligible for removal"), capacity.removableBytes)
            if capacity.removableBytes > 0 {
                Button(vaultText("Delete data of closed entries")) { cleaning = true }
            }
            if model.completed == .cleanJournal {
                Text(vaultText("Request and reply data deleted."))
            }
        } header: {
            Text(vaultText("Journal capacity"))
        } footer: {
            Text(
                vaultText(
                    "Cleanup keeps the history of decisions. It can free storage, but it does not reduce the number of records."
                )
            )
        }
        .alert(Text(vaultText("Delete request and reply data?")), isPresented: $cleaning) {
            Button(vaultText("Cancel"), role: .cancel) {}
            Button(vaultText("Delete data of closed entries"), role: .destructive) {
                guard phase == .active, model.status == status else { return }
                model.start(.cleanJournal)
            }
        } message: {
            Text(
                vaultText(
                    "This permanently removes request and reply data for closed entries, even recent ones. Pending operations and replies still available for delivery are kept."
                )
            )
        }
        .onChange(of: phase) { cleaning = false }
    }

    private func count(_ label: LocalizedStringResource, _ used: UInt32, _ limit: UInt32? = nil)
        -> some View
    {
        let format = IntegerFormatStyle<UInt32>.number.locale(locale)
        let maximum = limit.map { " / " + $0.formatted(format) } ?? ""
        return LabeledContent {
            Text(verbatim: (used.formatted(format) + maximum).inValueOrder()).monospacedDigit()
        } label: {
            Text(label)
        }
    }
}
