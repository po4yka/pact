// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// A trial request carries the key fingerprint in place of a contact name.
struct RequesterIdentity: View {
    let review: ApprovalReview
    @Environment(\.requesterAlias) private var alias

    var body: some View {
        if let fingerprint = review.requesterFingerprint {
            DeviceIdentity(
                name: review.requesterDevice,
                fingerprint: fingerprint,
                alias: alias
            )
        } else {
            ContactNames(localName: review.requester, deviceName: review.requesterDevice)
        }
    }
}

extension EnvironmentValues {
    /// The private name that the user gave the requester. It is never part of a request.
    @Entry var requesterAlias: String?
}

/// The private name of the user comes first, because the other phone chose its own name.
struct DeviceIdentity: View {
    let name: String
    let fingerprint: String
    var alias: String?
    /// A list of contacts shows the compact fingerprint.
    var large = true
    var copies = false
    var enlarge: (() -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let alias {
                Text(requestsText("Local name"))
                    .font(.subheadline)
                Text(verbatim: alias)
                    .font(.title3.bold())
                    .accessibilityAddTraits(.isHeader)
            }
            Text(requestsText("Device name (self-reported)"))
                .font(.subheadline)
            Text(verbatim: name)
                .font(alias == nil ? .title3.bold() : .body)
                .accessibilityAddTraits(alias == nil ? .isHeader : [])
            FingerprintBlock(
                fingerprint: fingerprint,
                large: large,
                copyOwner: copies ? name : nil,
                enlarge: enlarge
            )
        }
        .lineLimit(nil)
        .fixedSize(horizontal: false, vertical: true)
        .textCase(nil)
        .foregroundStyle(Color(uiColor: .label))
    }
}
