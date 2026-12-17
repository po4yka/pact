// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The local name of a contact and the device, for the header of a `Section`
/// (docs/DESIGN.md §4, §9.4).
///
/// The name is the name that the user gave during pairing. Candidate rule
/// (docs/DESIGN.md §4, §10.2): a name inside a request does not replace it.
/// The view shows the name and the device name exactly as the caller gives
/// them. In a section header, the text starts at the text inset of the rows.
/// VoiceOver reads the name as a heading.
public struct ContactNames: View {
    private let localName: String
    private let deviceName: String

    /// Creates the two lines for the contact `localName` and its device.
    public init(localName: String, deviceName: String) {
        self.localName = localName
        self.deviceName = deviceName
    }

    /// The name and the device name.
    public var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: localName)
                .font(.title2.weight(.semibold))
                .foregroundStyle(Color.primary)
                .accessibilityAddTraits(.isHeader)
            Text(verbatim: deviceName)
                .font(.subheadline)
                .foregroundStyle(Color.primary)
        }
        .textCase(nil)
    }
}

/// A section with the local name of a contact and the device in the header,
/// and a status view as its row (docs/DESIGN.md §4, §9.4).
///
/// Put the view directly in a `List`. The status view has the edges of the
/// cards of the list, and the names align with the text in the cards. A
/// caller that must set the focus or an identifier on the names composes
/// ``ContactNames`` and ``SwiftUI/View/statusRow()`` the same way.
public struct ContactHeader: View {
    private let localName: String
    private let deviceName: String
    private let status: StatusContent

    /// Creates a section for the contact `localName` and its device.
    public init(localName: String, deviceName: String, status: StatusContent) {
        self.localName = localName
        self.deviceName = deviceName
        self.status = status
    }

    /// The names in the header, and the status view.
    public var body: some View {
        Section {
            StatusView(status)
                .statusRow()
        } header: {
            ContactNames(localName: localName, deviceName: deviceName)
        }
    }
}

#if DEBUG
    #Preview("Contact header") {
        List {
            ContactHeader(
                localName: "Boris",
                deviceName: "iPhone of Boris",
                status: TrustStatePresentation.verified.content
            )
            Section {
                TermsRow("Amount", value: "500.00 GEL", style: .amount)
            }
        }
    }
#endif
