// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// Routes the user to the existing journal. It never opens a locked session.
public struct PhoneLossGuide: View {
    private let trial: Bool
    private let openContacts: (() -> Void)?

    /// Set the action only when the guide is outside the contact directory.
    public init(trial: Bool, openContacts: (() -> Void)? = nil) {
        self.trial = trial
        self.openContacts = openContacts
    }

    /// Shows only the steps available in this build.
    public var body: some View {
        DisclosureGroup {
            if trial {
                Text(requestsText("Prepare in advance")).font(.headline).accessibilityAddTraits(
                    .isHeader
                )
                Text(
                    requestsText(
                        "On this phone, save an encrypted archive and a signed revocation. Keep the two files and the archive key in three separate places."
                    )
                )
                Text(requestsText("I have a new phone")).font(.headline).accessibilityAddTraits(
                    .isHeader
                )
                Text(
                    requestsText(
                        "On the new phone, open the archive before pairing. It gives a read-only copy of contacts, history and preferences, without active keys or trust. Pair again in person."
                    )
                )
                Text(requestsText("My phone is lost")).font(.headline).accessibilityAddTraits(
                    .isHeader
                )
                Text(
                    requestsText(
                        "On another phone, send the saved revocation to your contacts or ask them to block the lost phone. For a linked phone, revoke it in “Trust history and permissions” on the primary phone and share the update with contacts who know both phones."
                    )
                )
                if let openContacts {
                    Text(
                        requestsText(
                            "Unlock Contacts separately to use the archive and device tools. Locking the vault does not revoke a phone."
                        )
                    )
                    Button(requestsText("Open Contacts"), action: openContacts)
                }
            } else {
                Text(
                    requestsText(
                        "This phone runs in local mode. You cannot pair devices, restore contacts or revoke a phone here. A vault lock protects only the vault on this phone."
                    )
                )
            }
        } label: {
            let title = Text(requestsText("If you lose your phone"))
            if openContacts == nil {
                SymbolRow(symbol: "questionmark.circle") { title }
            } else {
                title
            }
        }
        .accessibilityIdentifier("phone.loss")
    }
}
