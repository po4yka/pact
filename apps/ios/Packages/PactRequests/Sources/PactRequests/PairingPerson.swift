// SPDX-License-Identifier: MPL-2.0

import Foundation
import Observation
import PactCoreFFI
import PactDesign
import SwiftUI

/// The answer to "Who are you pairing with?". The user gives it at each pairing, because the core
/// cannot find it out: a peer can copy the identity value of another person.
@Observable
final class PairingPerson {
    /// The three answers.
    enum Kind: CaseIterable {
        /// The person is not in the contact list.
        case unknown
        /// The person has a new phone.
        case newPhone
        /// The person has the same phone.
        case samePhone

        var title: LocalizedStringResource {
            switch self {
            case .unknown: requestsText("A new contact")
            case .newPhone: requestsText("A contact who has a new phone")
            case .samePhone: requestsText("A contact with the same phone")
            }
        }

        var identifier: String {
            switch self {
            case .unknown: "pairing.who.new"
            case .newPhone: "pairing.who.replace"
            case .samePhone: "pairing.who.change"
            }
        }
    }

    let contacts: [SavedContact]
    private(set) var kind: Kind?
    private(set) var contact: SavedContact?

    /// With no saved contact, there is only one possible answer.
    init(contacts: [SavedContact]) {
        self.contacts = contacts
        kind = contacts.isEmpty ? .unknown : nil
    }

    func select(_ next: Kind) {
        kind = next
        contact = next != .unknown && contacts.count == 1 ? contacts.first : nil
    }

    func select(_ next: SavedContact) { contact = next }

    /// The answer for the core, or `nil` while it is not complete.
    var choice: PairingChoice? {
        switch (kind, contact) {
        case (.unknown, _): .newContact
        case (.newPhone, let contact?): .replaceContact(contact.id)
        case (.samePhone, let contact?): .changeRelationship(contact.id)
        default: nil
        }
    }
}

/// The question, its answers, and the contacts of an answer that names one.
struct PairingPersonField: View {
    let person: PairingPerson

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(requestsText("Who are you pairing with?"))
                .font(.headline)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            ForEach(PairingPerson.Kind.allCases, id: \.self) { kind in
                option(
                    Text(kind.title),
                    selected: person.kind == kind,
                    identifier: kind.identifier
                ) {
                    person.select(kind)
                }
            }
            if let kind = person.kind, kind != .unknown {
                Divider()
                ForEach(person.contacts) { contact in
                    option(
                        Text(verbatim: contact.shownName.inValueOrder()),
                        selected: person.contact == contact,
                        identifier: "pairing.who.contact"
                    ) {
                        person.select(contact)
                    }
                }
                if let contact = person.contact {
                    PairingEffect(name: contact.shownName, blocks: kind == .newPhone)
                }
            }
        }
        .foregroundStyle(Color(uiColor: .label))
    }

    private func option(
        _ title: Text,
        selected: Bool,
        identifier: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: selected ? "largecircle.fill.circle" : "circle")
                    .accessibilityHidden(true)
                title
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier(identifier)
    }
}

/// What the pairing does to the earlier relationship of a contact. The text names the contact.
struct PairingEffect: View {
    let name: String
    let blocks: Bool

    var body: some View {
        Text(
            blocks
                ? requestsText(
                    "When the pairing ends, Pact blocks the earlier phone of “\(name.isolated)”."
                )
                : requestsText(
                    "When the pairing ends, the new link replaces the earlier link with “\(name.isolated)”. The history stays."
                )
        )
        .fixedSize(horizontal: false, vertical: true)
        .accessibilityIdentifier("pairing.effect")
    }
}

extension SavedContact {
    /// The local annotation, or the signed device name.
    fileprivate var shownName: String { localAlias ?? name }
}
