// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The local name of a contact, the device, and a status view
/// (docs/DESIGN.md §4, §9.4).
///
/// The name is the name that the user gave during pairing. Candidate rule
/// (docs/DESIGN.md §4, §10.2): a name inside a request does not replace it.
/// The view shows the name and the device name exactly as the caller gives
/// them.
///
/// Use the view as the header of a `Section`. VoiceOver reads the name as a
/// heading.
public struct ContactHeader: View {
    private let localName: String
    private let deviceName: String
    private let status: StatusContent

    /// Creates a header for the contact `localName` and its device.
    public init(localName: String, deviceName: String, status: StatusContent) {
        self.localName = localName
        self.deviceName = deviceName
        self.status = status
    }

    /// The name, the device name, and the status view.
    public var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                // A section header sets a secondary foreground style, and the
                // hierarchical `.primary` style then resolves to it. The fixed
                // label colors keep the name readable.
                Text(verbatim: localName)
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(Color.primary)
                    .accessibilityAddTraits(.isHeader)
                Text(verbatim: deviceName)
                    .font(.subheadline)
                    .foregroundStyle(Color.secondary)
            }
            StatusView(status)
        }
        // A section header can change the case of its text. A name and a
        // device name show as the user wrote them.
        .textCase(nil)
        .padding(.bottom, 8)
    }
}

#if DEBUG
    #Preview("Contact header") {
        List {
            Section {
                TermsRow("Amount", value: "500.00 GEL", style: .tabularFigures)
            } header: {
                ContactHeader(
                    localName: "Boris",
                    deviceName: "iPhone of Boris",
                    status: TrustStatePresentation.verified.content
                )
            }
        }
    }
#endif
