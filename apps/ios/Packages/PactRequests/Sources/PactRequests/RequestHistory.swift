// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

struct HistoryLookup {
    let reference: Data?

    func match(in records: [JournalRecord]) -> JournalRecord? {
        guard let reference else { return nil }
        let matches = records.filter { $0.incoming && $0.historyRef == reference }
        return matches.count == 1 ? matches.first : nil
    }
}

struct RequestHistory: View {
    let model: SavedInbox
    var lookup: HistoryLookup? = nil
    @State private var confirmClear = false

    var body: some View {
        List {
            if let snapshot = model.snapshot {
                let match = lookup?.match(in: snapshot.records)
                if lookup != nil {
                    Text(
                        match == nil
                            ? requestsText(
                                "This request could not be identified. Do not sign again. Check the history below."
                            ) : requestsText("Request to check")
                    )
                    .font(.headline)
                }
                if snapshot.records.isEmpty {
                    Text(requestsText("No requests."))
                } else {
                    history(match.map { [$0] } ?? snapshot.records)
                }
            }
        }
        .navigationTitle(Text(requestsText("History")))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { LockJournal(model: model) }
        .disabled(!model.canSwitch)
        .confirmationDialog(
            Text(requestsText("Delete all completed history?")),
            isPresented: $confirmClear
        ) {
            Button(requestsText("Delete completed history"), role: .destructive) {
                Task { await model.update(.clearHistory) }
            }
        } message: {
            Text(
                requestsText(
                    "Copies that you saved or sent outside this list stay where they are. Requests on the other phone stay too."
                )
            )
        }
    }

    @ViewBuilder private func history(_ records: [JournalRecord]) -> some View {
        Section {
            ForEach(records.indices, id: \.self) { index in
                let record = records[index]
                DisclosureGroup {
                    Text(record.incoming ? requestsText("Incoming") : requestsText("Outgoing"))
                    RemoteVerificationLabel(method: record.remote)
                    if let claim = record.payment {
                        PaymentTermsRows(claim: claim)
                    }
                    if let extra = record.extra { OpenTermsRows(terms: extra) }
                    #if DEBUG
                        if let extra = record.extra { ActionTermsRows(terms: extra) }
                    #endif
                } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(verbatim: record.device).font(.headline)
                        Text(verbatim: record.fingerprint.inValueOrder()).font(
                            .caption.monospaced()
                        )
                        if let intent = record.status.title(for: record.intent) {
                            Text(intent)
                        }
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
                        .font(.subheadline).monospacedDigit()
                    }
                }
            }
            if lookup == nil {
                Button(requestsText("Delete completed history"), role: .destructive) {
                    confirmClear = true
                }
            }
        }
    }
}

struct OpenHistory: ToolbarContent {
    let model: SavedInbox
    let open: () -> Void

    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            if model.snapshot != nil {
                Button(action: open) {
                    Label {
                        Text(requestsText("History"))
                    } icon: {
                        Image(systemName: "clock.arrow.circlepath")
                    }
                }
                .accessibilityIdentifier("directory.history")
            }
        }
    }
}

struct LockJournal: ToolbarContent {
    let model: SavedInbox

    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarTrailing) {
            if model.snapshot != nil {
                Button {
                    model.lock()
                } label: {
                    Label {
                        Text(requestsText("Lock"))
                    } icon: {
                        Image(systemName: "lock")
                    }
                }
                .accessibilityIdentifier("directory.lock")
            }
        }
    }
}

extension JournalRecord.Status {
    func title(for intent: ApprovalIntent) -> LocalizedStringResource? {
        self == .revoked && intent == .contactCheck ? nil : intent.title
    }

    func text(for intent: ApprovalIntent) -> LocalizedStringResource {
        switch self {
        case .pending: requestsText("Waiting for an answer")
        case .reviewing: requestsText("Needs review")
        case .approved:
            intent == .paymentOpinion ? requestsText("No objection") : requestsText("Approved")
        case .declined:
            intent == .paymentOpinion ? requestsText("Advised against") : requestsText("Declined")
        case .cancelled: requestsText("Canceled")
        case .expired: requestsText("Expired")
        case .revoked:
            intent == .contactCheck
                ? requestsText("Device revoked")
                : requestsText("Request canceled because the contact’s device was revoked.")
        case .invalid: requestsText("Invalid reply")
        }
    }
}

/// The stored method is a channel name in English, or a witness from the core.
func remoteMethod(_ method: String) -> LocalizedStringResource {
    #if DEBUG
        if let chat = RemoteChat(rawValue: method) { return chat.name }
    #endif
    return "\(method.isolatedWitness)"
}

struct RemoteVerificationLabel: View {
    let method: String?
    var verifiedAt: Date?
    var showsStatus = true

    var body: some View {
        if let method {
            if showsStatus { Text(requestsText("Remote · Keys not checked in person")) }
            Text(remoteMethod(method))
            if let verifiedAt {
                Text(
                    verifiedAt,
                    format: Date.FormatStyle(
                        date: .abbreviated,
                        time: .shortened,
                        locale: .current.latinDigits,
                        calendar: Calendar(identifier: .gregorian)
                    )
                )
            }
        }
    }
}
