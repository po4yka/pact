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
            title: requestsText("Block this device here?"),
            message: requestsText(
                "This phone will reject requests and replies from the device below and close open requests with it. You cannot undo this. The contact and other phones do not get a message."
            ),
            detail: contact.name + "\n" + contact.fingerprint,
            action: requestsText("Block device"),
            destructive: true,
            identifier: "directory.revoke",
            onAction: onRevoke
        )
    }
}
