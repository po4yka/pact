// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// The restored records: unverified and read-only.
    struct ArchivedRows: View {
        let data: ArchivedData
        let requestDeletion: () -> Void
        @Environment(\.archiveHaptics) private var preference

        var body: some View {
            if data.replacement != nil || !data.contacts.isEmpty || !data.history.isEmpty
                || data.haptics != nil
            {
                Section {
                    Text(
                        requestsText(
                            "These entries are unverified and read-only. They cannot authorize requests."
                        )
                    )
                    if let setting = data.haptics {
                        Text(
                            setting == .enabled
                                ? requestsText("Haptics were on.")
                                : requestsText("Haptics were off.")
                        )
                        if let preference, preference.wrappedValue != (setting == .enabled) {
                            Button(requestsText("Apply this setting until restart")) {
                                preference.wrappedValue = setting == .enabled
                            }
                        }
                    }
                    ForEach(data.contacts.indices, id: \.self) { index in
                        let contact = data.contacts[index]
                        VStack(alignment: .leading) {
                            Text(verbatim: contact.name)
                            Text(verbatim: contact.fingerprint.inValueOrder()).font(
                                .caption.monospaced()
                            )
                            if contact.revoked { Text(requestsText("Device revoked")) }
                        }
                    }
                    ForEach(data.history.indices, id: \.self) { index in
                        archivedRecord(data.history[index])
                    }
                    Button(requestsText("Delete restored data"), role: .destructive) {
                        requestDeletion()
                    }
                } header: {
                    Text(requestsText("Restored data"))
                }
            }
        }

        private func archivedRecord(_ record: JournalRecord) -> some View {
            DisclosureGroup {
                Text(verbatim: record.fingerprint.inValueOrder()).font(.caption.monospaced())
                Text(record.incoming ? requestsText("Incoming") : requestsText("Outgoing"))
                if let intent = record.status.title(for: record.intent) {
                    Text(intent)
                }
                if let payment = record.payment { PaymentTermsRows(claim: payment) }
                if let extra = record.extra { ActionTermsRows(terms: extra) }
            } label: {
                VStack(alignment: .leading) {
                    Text(verbatim: record.device)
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
                }
            }
        }
    }
#endif
