// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// The presentation of each trust state of docs/ARCHITECTURE.md §5.5: the
/// status role, the symbol, and the label of the table in docs/DESIGN.md
/// §3.2.
///
/// The Rust core decides the trust state of a contact. This type only gives
/// the presentation of a state that Rust reports: it takes no trust decision
/// (INVARIANTS.md, invariant 1). No Rust model of the trust states exists yet, so
/// the caller selects the case. The labels are in the String Catalog of this
/// package (docs/DESIGN.md §6.1).
public nonisolated enum TrustStatePresentation: Sendable, CaseIterable {
    /// `Verified`: the selected pairing procedure is complete.
    case verified
    /// `Unverified`: the binding of the contact to a person is not verified.
    case unverified
    /// `ChangePending`: new keys or permissions are proposed.
    case changePending
    /// `Stale`: it is not confirmed that the available state is current.
    case stale
    /// `Suspended`: the local policy temporarily prohibits use.
    case suspended
    /// `Revoked`: a valid revocation event is known.
    case revoked
    /// `RecoveryPending`: new keys are in verification after loss of access.
    case recoveryPending

    /// The content of the status view of the state.
    public var content: StatusContent {
        StatusContent(role: role, symbolName: symbolName, label: label)
    }

    /// The color role. Only `verified` uses the verified role.
    public var role: StatusRole {
        switch self {
        case .verified: .verified
        case .unverified, .suspended: .neutral
        case .changePending, .stale, .recoveryPending: .attention
        case .revoked: .rejected
        }
    }

    /// The name of the SF Symbol.
    public var symbolName: String {
        switch self {
        case .verified: "checkmark.seal.fill"
        case .unverified: "questionmark.circle"
        case .changePending, .recoveryPending: "arrow.triangle.2.circlepath"
        case .stale: "clock.arrow.circlepath"
        case .suspended: "pause.circle"
        case .revoked: "xmark.octagon.fill"
        }
    }

    /// The localized label.
    public var label: LocalizedStringResource {
        switch self {
        case .verified:
            LocalizedStringResource(
                "Verified in person",
                bundle: .designModule,
                comment: "Trust state label: the pairing in person is complete."
            )
        case .unverified:
            LocalizedStringResource(
                "Not verified",
                bundle: .designModule,
                comment: "Trust state label: the contact is not linked to a person yet."
            )
        case .changePending:
            LocalizedStringResource(
                "Change proposed",
                bundle: .designModule,
                comment: "Trust state label: the contact proposed new keys or permissions."
            )
        case .stale:
            LocalizedStringResource(
                "Key data may be out of date",
                bundle: .designModule,
                comment: "Trust state label: Pact cannot confirm that the key data is current."
            )
        case .suspended:
            LocalizedStringResource(
                "Paused on this device",
                bundle: .designModule,
                comment: "Trust state label: the user or the local policy paused the contact."
            )
        case .revoked:
            LocalizedStringResource(
                "Revoked",
                bundle: .designModule,
                comment: "Trust state label: a valid revocation of the keys is known."
            )
        case .recoveryPending:
            LocalizedStringResource(
                "New keys waiting for verification",
                bundle: .designModule,
                comment: "Trust state label: the contact lost access and has new keys."
            )
        }
    }
}

extension LocalizedStringResource.BundleDescription {
    /// The resource bundle of this package, which has the String Catalog.
    nonisolated static var designModule: Self {
        .atURL(Bundle.module.bundleURL)
    }
}
