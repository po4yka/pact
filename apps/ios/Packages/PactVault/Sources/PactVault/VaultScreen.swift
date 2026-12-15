// SPDX-License-Identifier: MPL-2.0

internal import Foundation
internal import PactCoreFFI
public import SwiftUI

/// The controls for the local encrypted vault.
public struct VaultScreen: View {
    private let model: VaultModel
    @Environment(\.scenePhase) private var phase
    @State private var draft = ""
    @State private var confirmingRotation = false
    @State private var readiness: VaultReadiness?

    /// Shows the vault session from the composition root.
    public init(model: VaultModel) {
        self.model = model
    }

    /// Shows only actions that apply to the current view state.
    public var body: some View {
        Group {
            if model.status == nil && !model.isBusy {
                VaultAccess(
                    entry: model.entry,
                    checking: model.checking,
                    failure: model.error,
                    readiness: readiness,
                    perform: perform,
                    retry: { Task { await refresh() } }
                )
            } else {
                settings
            }
        }
        .navigationTitle("Vault")
        .task(id: phase == .active && model.screenVisible && model.status == nil && !model.isBusy) {
            guard model.status == nil, !model.isBusy else { return }
            await refresh(retry: false)
        }
        .disabled(!model.screenVisible || phase != .active)
        .onChange(of: model.screenVisible) { confirmingRotation = false }
        .onChange(of: model.status, initial: true) {
            confirmingRotation = false
            draft = model.status?.label ?? ""
        }
        .onChange(of: model.error) {
            if let error = model.error {
                AccessibilityNotification.Announcement(String(localized: error.vaultMessage)).post()
            }
        }
        .onChange(of: phase) { confirmingRotation = false }
    }

    private func refresh(retry: Bool = true) async {
        guard phase == .active, model.screenVisible else { return }
        let result = await VaultReadiness.check()
        guard !Task.isCancelled, phase == .active, model.screenVisible else { return }
        readiness = result
        if retry || model.error == nil { await model.checkEntry() }
    }

    private var settings: some View {
        Form {
            if let status = model.status {
                nameControls(status)
                Section("Stored data") {
                    Text(
                        "This key protects data on this device. Changing it keeps your saved data."
                    )
                    LabeledContent("Encryption key generation") {
                        Text(status.keyGeneration.formatted()).foregroundStyle(.primary)
                    }
                    Button("Rotate encryption key") { perform(.rotateDataKey) }
                }
                .disabled(model.isBusy)
                recipientControls(status)
                    .disabled(model.isBusy)
            }
            if model.isBusy { ProgressView("Working") }
            Button("Lock vault") { model.lock() }
        }
    }

    private func nameControls(_ status: VaultStatus) -> some View {
        Section("Vault name") {
            Picker("Name", selection: $draft) {
                if !["Personal", "Work", "Family"].contains(status.label) {
                    Text(status.label.isEmpty ? "Choose a name" : status.label)
                        .tag(status.label)
                }
                Text("Personal").tag("Personal")
                Text("Work").tag("Work")
                Text("Family").tag("Family")
            }
            Button("Save name") { perform(.setLabel(draft)) }
                .disabled(draft == status.label || draft.isEmpty)
            if draft != status.label {
                Text("Leaving the vault discards the unsaved name.").font(.callout)
            }
        }
        .disabled(model.isBusy)
    }

    private func recipientControls(_ status: VaultStatus) -> some View {
        Section("Incoming messages") {
            Text(
                "The recipient key lets this device open encrypted messages. It is separate from the key for stored data."
            )
            LabeledContent("Recipient key generation") {
                Text(status.recipientGeneration.formatted())
            }
            if let previous = status.retiringGeneration {
                Text(
                    "At the last check, Pact retained recipient key generation \(previous.formatted())."
                )
            }
            Button("Check recipient key storage") { perform(.verifyRecipientSeed) }
            if model.verifiedSeed { Text("The stored recipient key matches this vault.") }
            Button("Rotate recipient key") {
                guard phase == .active, model.screenVisible else { return }
                confirmingRotation = true
            }
            .alert("Rotate recipient key?", isPresented: $confirmingRotation) {
                Button("Cancel", role: .cancel) {}
                Button("Confirm recipient key rotation", role: .destructive) {
                    guard model.status == status else { return }
                    perform(.rotateRecipientSeed)
                }
            } message: {
                Text(
                    """
                    This replaces the local X-Wing key. Pact can use the previous key \
                    only to receive, for up to 24 hours. A device restart, an uncertain \
                    clock or another rotation ends this period immediately. After that \
                    Pact cannot open messages for the previous key.
                    """
                )
            }
        }
    }

    private func perform(_ action: VaultAction) {
        guard phase == .active, model.screenVisible else { return }
        model.start(action)
    }
}

struct VaultAccess: View {
    let entry: VaultEntry?
    let checking: Bool
    let failure: PactCoreError?
    let readiness: VaultReadiness?
    let perform: (VaultAction) -> Void
    let retry: () -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Text(
                    "Pact helps you verify contacts. This version only manages an encrypted vault on this device."
                )
                if let failure {
                    Text(failure.vaultMessage).font(.body.weight(.medium))
                }
                if checking || (entry == nil && failure == nil) {
                    ProgressView("Checking vault")
                } else {
                    Button {
                        if let next {
                            perform(next == .unlock ? .unlock : .create)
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
                if let readiness {
                    Divider()
                    Text("Device support").font(.headline).accessibilityAddTraits(.isHeader)
                    Text(readiness.authentication.guidance).font(.callout)
                    Text(readiness.signingGuidance).font(.callout)
                }
            }
            .frame(maxWidth: 540, alignment: .leading)
            .padding()
        }
    }

    private var next: VaultEntry? {
        readiness?.authentication == .needsPasscode ? nil : entry
    }
}

extension VaultEntry {
    var title: LocalizedStringKey {
        switch self {
        case .create: "Create vault"
        case .resume: "Continue setup"
        case .unlock: "Unlock vault"
        }
    }
}

extension PactCoreError {
    fileprivate var vaultMessage: LocalizedStringResource {
        switch self {
        case .unsupportedCapability:
            "Check your device passcode in Settings. Pact needs a protected Keychain on this iPhone."
        case .locked: "The vault is locked. Check it again to unlock it."
        case .cancelled: "The operation stopped. Check the vault to try again."
        case .invalidEvidence:
            "Pact cannot verify the vault. Keep the data and check the device again."
        case .staleState: "The vault changed. Unlock it again."
        case .storageFailure: "Pact cannot access the vault. Check device support, then try again."
        case .malformedInput: "Pact cannot read this format. Check the vault again."
        case .internalFailure: "Pact could not complete the operation. Try again."
        case .outcomeUnknown:
            "The change may be saved. Unlock the vault again to see the current state."
        }
    }
}
