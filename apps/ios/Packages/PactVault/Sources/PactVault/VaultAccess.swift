// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import SwiftUI

/// The entry action and its progress share a position. Technical details stay below it.
struct VaultAccess: View {
    let entry: VaultEntry?
    let checking: Bool
    let failure: PactCoreError?
    let readiness: VaultReadiness?
    let perform: (VaultEntry) -> Void
    let retry: () -> Void
    var opening = false
    @State private var expanded = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                introduction
                action
                if let readiness {
                    support(readiness)
                }
            }
            .frame(maxWidth: 500)
            .padding(.horizontal, 20)
            .padding(.vertical, 28)
            .frame(maxWidth: .infinity)
        }
        .background(Color(uiColor: .systemGroupedBackground))
    }

    @ViewBuilder private var introduction: some View {
        if let failure {
            ContentUnavailableView {
                Label(
                    failure == .outcomeUnknown ? "Check the change" : "Vault unavailable",
                    systemImage: "exclamationmark.triangle"
                )
            } description: {
                Text(failure.vaultMessage).foregroundStyle(.primary)
            }
        } else if let entry {
            VStack(spacing: 12) {
                if entry == .create {
                    SplitDisc(stage: 0)
                        .frame(width: 104, height: 104)
                        .accessibilityHidden(true)
                } else {
                    Image(systemName: entry == .unlock ? "lock" : "arrow.clockwise.circle")
                        .font(.system(size: 50, weight: .regular))
                        .frame(height: 90)
                        .accessibilityHidden(true)
                }
                Text(entry.heading)
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                if entry == .create {
                    Text("Pact stores your encrypted data on this device.")
                } else if entry == .resume {
                    Text("Continue setup on this device.")
                }
            }
            .multilineTextAlignment(.center)
        }
        if let readiness, !checking {
            if readiness.authentication.requiresAction || (entry == .unlock && failure == nil) {
                Text(readiness.authentication.guidance)
                    .multilineTextAlignment(.center)
            }
        }
    }

    @ViewBuilder private var action: some View {
        if checking || (entry == nil && failure == nil) {
            ProgressView("Checking vault")
                .frame(minHeight: 60)
        } else if opening, let entry {
            ProgressView(entry.progress)
                .frame(minHeight: 60)
        } else {
            Button {
                if let next {
                    perform(next)
                } else {
                    retry()
                }
            } label: {
                Text(next?.title ?? "Check again")
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(.borderedProminent)
            .tint(.primary)
            .foregroundStyle(.background)
        }
    }

    private func support(_ readiness: VaultReadiness) -> some View {
        DisclosureGroup(isExpanded: $expanded) {
            VStack(alignment: .leading, spacing: 12) {
                Divider()
                if !readiness.authentication.requiresAction {
                    Text(readiness.authentication.guidance)
                }
                Text(readiness.signingGuidance)
                Text("These checks do not test access to the vault.")
            }
            .font(.callout)
            .padding(.vertical, 8)
        } label: {
            Label("Device support", systemImage: "iphone")
                .font(.headline)
                .frame(minHeight: 44)
        }
        .tint(.primary)
        .padding(.horizontal, 18)
        .padding(.vertical, 6)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: .rect(cornerRadius: 20))
        .transaction { transaction in
            if reduceMotion { transaction.disablesAnimations = true }
        }
    }

    private var next: VaultEntry? {
        guard let readiness, !readiness.authentication.requiresAction else { return nil }
        return entry
    }
}

extension VaultAuthentication {
    var requiresAction: Bool {
        self == .needsPasscode || self == .authenticationUnavailable
    }
}

extension VaultEntry {
    fileprivate var heading: LocalizedStringKey {
        switch self {
        case .create: "Your local vault"
        case .resume: "Setup is incomplete"
        case .unlock: "Vault locked"
        }
    }

    var title: LocalizedStringKey {
        switch self {
        case .create: "Create vault"
        case .resume: "Continue setup"
        case .unlock: "Unlock vault"
        }
    }

    fileprivate var progress: LocalizedStringKey {
        switch self {
        case .create: "Creating vault"
        case .resume: "Continuing setup"
        case .unlock: "Unlocking vault"
        }
    }
}

extension PactCoreError {
    var vaultMessage: LocalizedStringResource {
        switch self {
        case .unsupportedCapability:
            "Check your passcode in Settings. Pact needs a protected Keychain on this device."
        case .locked: "The vault is locked. Check it again to unlock it."
        case .cancelled: "The operation stopped. Check the vault to try again."
        case .invalidEvidence:
            "Pact cannot verify the vault. Keep the data and check the device again."
        case .staleState: "The vault changed. Unlock it again."
        case .storageFailure: "Pact cannot access the vault. Unlock your device and check again."
        case .malformedInput: "Pact cannot read this format. Check the vault again."
        case .internalFailure: "Pact could not complete the operation. Try again."
        case .outcomeUnknown:
            "The change may be saved. Unlock the vault again to see the current state."
        }
    }
}
