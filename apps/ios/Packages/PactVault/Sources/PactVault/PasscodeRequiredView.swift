// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// The notice of a device without a passcode, with the texts of the vault.
/// Other areas that need a device passcode show it, so that the
/// application says it one way.
public struct PasscodeRequiredView: View {
    @State private var readiness: VaultReadiness?

    /// Creates the notice.
    public init() {}

    /// The heading, then the guidance that names the Settings item.
    public var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                Image(systemName: "lock")
                    .font(.system(size: 50))
                    .frame(height: 90)
                    .accessibilityHidden(true)
                Text(vaultText("Set a device passcode"))
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                Text(guidance)
            }
            .multilineTextAlignment(.center)
            .padding(24)
            .frame(maxWidth: .infinity)
        }
        .accessibilityIdentifier("requests.passcode")
        .task { readiness = await VaultReadiness.check() }
    }

    private var guidance: LocalizedStringResource {
        guard let readiness, readiness.authentication == .needsPasscode else {
            return VaultAuthentication.needsPasscode.guidance
        }
        return readiness.authenticationGuidance
    }
}
