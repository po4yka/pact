// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The identity of a contact: the names, the fingerprint and an open request. The trust status is
/// not here, because it is a container of its own below the card.
struct ContactCard: View {
    let contact: SavedContact
    var isNew = false
    var open: JournalRecord?
    /// Opens the sheet with large rows. Without it the card shows the large fingerprint.
    var enlarge: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SymbolRow(symbol: "iphone") {
                VStack(alignment: .leading, spacing: 8) {
                    if let alias = contact.localAlias {
                        DeviceName(name: alias, source: requestsText("Local name"))
                    }
                    DeviceName(
                        name: contact.name,
                        source: requestsText("Device name (self-reported)"),
                        isTitle: contact.localAlias == nil
                    )
                    if isNew { NewContactLabel() }
                }
            }
            FingerprintBlock(
                fingerprint: contact.fingerprint,
                large: enlarge == nil,
                copyOwner: contact.name,
                enlarge: enlarge
            )
            .cardBox()
            if let open {
                SymbolRow(symbol: "clock") { Text(open.status.text(for: open.intent)) }
                    .accessibilityIdentifier("directory.openRequest")
            }
        }
        .padding(.vertical, 4)
        .fixedSize(horizontal: false, vertical: true)
        .foregroundStyle(Color(uiColor: .label))
    }
}

/// A name with its source below it.
struct DeviceName: View {
    let name: String
    let source: LocalizedStringResource
    var isTitle = true

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: name)
                .font(isTitle ? .headline : .body)
                .accessibilityAddTraits(isTitle ? .isHeader : [])
            Text(source).font(.subheadline)
        }
    }
}

extension FingerprintBlock {
    /// The fingerprint in a box of a device card.
    func cardBox() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .padding(EdgeInsets(top: 6, leading: 12, bottom: 12, trailing: 8))
            .background(Color(uiColor: .systemGroupedBackground), in: .rect(cornerRadius: 12))
    }
}

/// A symbol before a text or a field. At an accessibility text size, a label in a list wraps its
/// text below the symbol, thus the row has no symbol there.
struct SymbolRow<Content: View>: View {
    let symbol: String
    @ViewBuilder let content: Content
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        if typeSize.isAccessibilitySize {
            content
        } else {
            Label {
                content
            } icon: {
                Image(systemName: symbol).accessibilityHidden(true)
            }
        }
    }
}

/// A row of the directory that opens a screen or starts a task.
struct DirectoryRow: View {
    let title: LocalizedStringResource
    let symbol: String
    var details: [LocalizedStringResource] = []
    var count: Int?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                SymbolRow(symbol: symbol) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title)
                        ForEach(details.indices, id: \.self) { index in
                            Text(details[index]).font(.subheadline)
                        }
                    }
                }
                Spacer()
                if let count { Text(count, format: .number) }
                Image(systemName: "chevron.forward")
                    .font(.footnote.weight(.semibold))
                    .accessibilityHidden(true)
            }
        }
    }
}

/// The section with the status of a contact below the section of its card.
struct ContactStatusSection: View {
    let contact: SavedContact
    let model: SavedInbox

    var body: some View {
        #if DEBUG
            Section {
                ContactStatus(contact: contact) {
                    ContactTrustLabel(
                        contact: contact,
                        trust: model.trust,
                        rotating: model.snapshot?.rotating(contact) == true,
                        textInset: 12
                    )
                }
            }
            .listSectionSpacing(0)
        #else
            if contact.remote != nil {
                Section { ContactStatus(contact: contact) {} }.listSectionSpacing(0)
            }
        #endif
    }
}

/// The status of a contact below its card, with the edges of the card.
struct ContactStatus<Trust: View>: View {
    let contact: SavedContact
    @ViewBuilder let trust: Trust

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if contact.remote != nil {
                StatusView(RequesterTrust.remote.presentation)
                RemoteVerificationLabel(
                    method: contact.remote,
                    verifiedAt: contact.verifiedAt,
                    showsStatus: false
                )
                .padding(.horizontal, 12)
            }
            trust
        }
        .fixedSize(horizontal: false, vertical: true)
        .listRowSeparator(.hidden)
        .statusRow()
    }
}
