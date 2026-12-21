// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The confirmation that revokes a saved contact on this phone. It names the device, so it is a
/// sheet with the privacy cover: the cover does not hide a confirmation dialog
/// (docs/DESIGN.md §9.1).
struct RevokeContactSheet: View {
    let contact: SavedContact
    let onRevoke: () -> Void

    var body: some View {
        confirmation.privacyCover()
    }

    /// The content below the cover.
    var confirmation: some View {
        ConfirmationSheet(
            title: requestsText("Revoke this device here?"),
            message: requestsText(
                "Pact will reject new requests and replies from the device below on this phone."
            ),
            detail: contact.name + "\n" + contact.fingerprint,
            action: requestsText("Revoke device"),
            destructive: true,
            identifier: "directory.revoke",
            onAction: onRevoke
        )
    }
}
