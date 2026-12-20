// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

struct RequestHistory: View {
    let model: SavedInbox
    @State private var confirmClear = false

    var body: some View {
        List {
            if let snapshot = model.snapshot {
                if snapshot.records.isEmpty {
                    Text(requestsText("No requests."))
                } else {
                    history(snapshot)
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
        }
    }

    @ViewBuilder private func history(_ snapshot: JournalSnapshot) -> some View {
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
