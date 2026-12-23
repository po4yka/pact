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
    var signInCancelled = false
    var presentedDisc = true
    var mode: String?
    var onDiscAppearance: () -> Void = {}
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var confirmingReset = false

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                introduction
                if let mode, !opening, failure == nil {
                    Text(verbatim: mode).font(.subheadline).multilineTextAlignment(.center)
                }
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
            VStack(spacing: 12) {
                Image(systemName: failure == .cancelled ? "lock" : "exclamationmark.triangle")
                    .font(.system(size: 50))
                    .frame(height: 90)
                    .accessibilityHidden(true)
                Text(failure.heading(signInCancelled: signInCancelled))
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                Text(failure.vaultMessage)
            }
            .multilineTextAlignment(.center)
        } else if !checking, readiness?.authentication == .needsPasscode {
            VStack(spacing: 12) {
                Image(systemName: "lock")
                    .font(.system(size: 50))
                    .frame(height: 90)
                    .accessibilityHidden(true)
                Text(vaultText("Set a device passcode"))
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
            }
            .multilineTextAlignment(.center)
        } else if let entry {
            VStack(spacing: 12) {
                if entry == .create || entry == .unlock {
                    accessDisc
                } else {
                    Image(
                        systemName: entry == .orphaned
                            ? "exclamationmark.triangle" : "arrow.clockwise.circle"
                    )
                    .font(.system(size: 50, weight: .regular))
                    .frame(height: 90)
                    .accessibilityHidden(true)
                }
                Text(entry.heading)
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                if entry == .create {
                    Text(
                        vaultText(
                            "Pact stores your encrypted data on this device. If you turn off the device passcode, even for a short time, the vault data and saved contacts are lost and cannot be recovered."
                        )
                    )
                } else if entry == .resume {
                    Text(vaultText("Continue setup on this device."))
                } else if entry == .orphaned {
                    Text(
                        vaultText(
                            "Pact cannot find the earlier vault data on this device. It cannot be recovered. You can delete the old keys and create a new vault."
                        )
                    )
                }
            }
            .multilineTextAlignment(.center)
        }
        if let readiness, !checking {
            if readiness.authentication.requiresAction || (entry == .unlock && failure == nil) {
                Text(readiness.authenticationGuidance)
                    .multilineTextAlignment(.center)
            }
            if readiness.authentication == .needsPasscode, failure == nil {
                Text(vaultText("Pact checks again when you return."))
                    .multilineTextAlignment(.center)
            }
        }
    }

    private var accessDisc: some View {
        SplitDisc(stage: 0, separation: presentedDisc || reduceMotion ? 0 : 0.34)
            .animation(
                PactMotion.slowSpatial.animation(reduceMotion: reduceMotion),
                value: presentedDisc
            )
            .animation(PactMotion.fastSpatial.animation(reduceMotion: reduceMotion)) { disc in
                disc.scaleEffect(opening && !reduceMotion ? 0.96 : 1)
            }
            .frame(width: 104, height: 104)
            .transaction { $0.animation = nil }
            .onAppear(perform: onDiscAppearance)
    }

    @ViewBuilder private var action: some View {
        if checking || (entry == nil && failure == nil) {
            ProgressView { Text(vaultText("Checking vault")) }
                .frame(minHeight: 60)
        } else if opening, let entry {
            ProgressView { Text(entry.progress) }
                .frame(minHeight: 60)
        } else if next == .orphaned {
            reset
        } else {
            Button {
                if let next {
                    perform(next)
                } else {
                    retry()
                }
            } label: {
                Text(actionTitle)
                    .font(.title3.bold())
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(.borderedProminent)
        }
    }

    @ViewBuilder private var reset: some View {
        Button(role: .destructive) {
            confirmingReset = true
        } label: {
            Text(actionTitle)
                .font(.title3.bold())
                .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.bordered)
        .accessibilityIdentifier("vault.reset")
        .onDisappear { confirmingReset = false }
        .alert(Text(vaultText("Delete the old vault keys?")), isPresented: $confirmingReset) {
            Button(role: .cancel) {
            } label: {
                Text(vaultText("Cancel"))
            }
            Button(role: .destructive) {
                perform(.orphaned)
            } label: {
                Text(vaultText("Delete old keys"))
            }
        } message: {
            Text(
                vaultText(
                    "You cannot undo this. If the earlier data returns, Pact cannot open it."
                )
            )
        }
        Button {
            retry()
        } label: {
            Text(vaultText("Check again")).frame(minHeight: 44)
        }
    }

    private func support(_ readiness: VaultReadiness) -> some View {
        DisclosureGroup {
            VStack(alignment: .leading, spacing: 12) {
                Divider()
                if !readiness.authentication.requiresAction {
                    Text(readiness.authentication.guidance)
                }
                Text(readiness.signingGuidance)
                Text(vaultText("These checks do not test access to the vault."))
            }
            .font(.callout)
            .padding(.vertical, 8)
        } label: {
            Label {
                Text(vaultText("Device support"))
            } icon: {
                Image(systemName: "iphone")
            }
            .font(.headline)
            .foregroundStyle(Color(uiColor: .label))
            .frame(minHeight: 44)
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 6)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: .rect(cornerRadius: 20))
        .transaction { transaction in
            if reduceMotion { transaction.disablesAnimations = true }
        }
    }

    private var actionTitle: LocalizedStringResource {
        if failure == .cancelled { return vaultText("Try again") }
        if failure == .outcomeUnknown { return vaultText("Check the last change") }
        return next?.title ?? vaultText("Check again")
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
    fileprivate var heading: LocalizedStringResource {
        switch self {
        case .create: vaultText("Your local vault")
        case .resume: vaultText("Setup is incomplete")
        case .unlock: vaultText("Vault locked")
        case .orphaned: vaultText("Vault unavailable")
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .create: vaultText("Create vault")
        case .resume: vaultText("Continue setup")
        case .unlock: vaultText("Unlock vault")
        case .orphaned: vaultText("Delete old keys")
        }
    }

    fileprivate var progress: LocalizedStringResource {
        switch self {
        case .create: vaultText("Creating vault")
        case .resume: vaultText("Continuing setup")
        case .unlock: vaultText("Unlocking vault")
        case .orphaned: vaultText("Checking vault")
        }
    }
}

extension PactCoreError {
    func heading(signInCancelled: Bool) -> LocalizedStringResource {
        switch self {
        case .cancelled:
            signInCancelled ? vaultText("Sign-in canceled") : vaultText("Action canceled")
        case .outcomeUnknown: vaultText("Change not confirmed")
        default: vaultText("Vault unavailable")
        }
    }

    var vaultMessage: LocalizedStringResource {
        switch self {
        case .unsupportedCapability:
            vaultText(
                "Check your passcode in Settings. Pact needs a passcode to protect the vault on this device."
            )
        case .locked: vaultText("The vault is locked. Check it again to unlock it.")
        case .cancelled: vaultText("Your vault is locked. You can try again when you are ready.")
        case .invalidEvidence:
            vaultText("Pact cannot verify the vault. Keep the data and check the device again.")
        case .staleState: vaultText("The vault changed. Unlock it again.")
        case .storageFailure:
            vaultText(
                "Pact cannot access the vault. Unlock this device and check again. If the passcode was turned off after you created the vault, its data cannot be recovered."
            )
        case .malformedInput: vaultText("Pact cannot read this format. Check the vault again.")
        case .internalFailure: vaultText("Pact could not complete the operation. Try again.")
        case .outcomeUnknown:
            vaultText(
                "The change may be saved. Unlock the vault to check it. Pact will not repeat the change."
            )
        }
    }
}
