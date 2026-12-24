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
                "This phone will reject requests and replies from the device below and close open requests with it. To use the device again, you must remove it from Blocked devices. You must also block this phone on the other device and remove it from Blocked devices there. Then pair again. If the other device cannot remove this phone, you cannot pair again. The contact and other phones do not get a message. You cannot remove a device that is part of a link between two phones."
            ),
            detail: contact.name + "\n" + contact.fingerprint,
            action: requestsText("Block this device"),
            destructive: true,
            identifier: "directory.revoke",
            onAction: onRevoke
        )
    }
}
