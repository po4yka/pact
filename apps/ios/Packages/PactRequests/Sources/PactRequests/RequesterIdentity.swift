// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// A trial request carries the key fingerprint in place of a contact name.
struct RequesterIdentity: View {
    let review: ApprovalReview

    var body: some View {
        if let fingerprint = review.requesterFingerprint {
            DeviceIdentity(name: review.requesterDevice, fingerprint: fingerprint)
        } else {
            ContactNames(localName: review.requester, deviceName: review.requesterDevice)
        }
    }
}

struct DeviceIdentity: View {
    let name: String
    let fingerprint: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(requestsText("Device name (self-reported)"))
                .font(.subheadline)
            Text(verbatim: name)
                .font(.title3.bold())
                .accessibilityAddTraits(.isHeader)
            Text(requestsText("Device fingerprint"))
                .font(.subheadline)
            Text(verbatim: fingerprint)
                .font(.callout.monospaced())
        }
        .lineLimit(nil)
        .fixedSize(horizontal: false, vertical: true)
        .textCase(nil)
        .foregroundStyle(Color(uiColor: .label))
    }
}
