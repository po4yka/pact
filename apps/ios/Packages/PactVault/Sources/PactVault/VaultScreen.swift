// SPDX-License-Identifier: MPL-2.0

internal import PactCoreFFI
public import SwiftUI

/// The controls for the local encrypted vault.
public struct VaultScreen: View {
    private let model: VaultModel
    @Environment(\.scenePhase) private var phase
    @State private var confirmingRotation = false
    @State private var readiness: VaultReadiness?

    /// Shows the vault session from the composition root.
    public init(model: VaultModel) {
        self.model = model
    }

    /// Shows only actions that apply to the current view state.
    public var body: some View {
        Form {
            if let status = model.status {
                Section("Local vault") {
                    LabeledContent("Data key generation") { Text(status.keyGeneration.formatted()) }
                    if !status.label.isEmpty {
                        LabeledContent("Saved label") { Text(verbatim: status.label) }
                    }
                    Menu("Set vault label") {
                        Button("Personal") { perform(.setLabel("Personal")) }
                        Button("Work") { perform(.setLabel("Work")) }
                        Button("Family") { perform(.setLabel("Family")) }
                    }
                    Button("Rotate data encryption key") { perform(.rotateDataKey) }
                }
                .disabled(model.isBusy)
                recipientControls(status)
                    .disabled(model.isBusy)
            } else if !model.isBusy {
                accessControls
            }
            if model.isBusy { ProgressView("Working") }
            if model.status != nil || model.isBusy {
                Button("Lock vault") {
                    model.lock()
                }
            }
            if let error = model.error {
                Text(error.vaultMessage)
                    .accessibilityAddTraits(.isStaticText)
            }
        }
        .navigationTitle("Vault")
        .disabled(!model.screenVisible || phase != .active)
        .onChange(of: model.screenVisible) { confirmingRotation = false }
        .onChange(of: model.status) { confirmingRotation = false }
        .onChange(of: phase) { confirmingRotation = false }
    }

    private var accessControls: some View {
        Section {
            Button("Unlock vault") { perform(.unlock) }
            Button("Create vault") { perform(.create) }
        } footer: {
            if let readiness {
                Text(readiness.authentication.guidance)
                Text(readiness.signingGuidance)
            }
        }
        .task(id: phase == .active && model.screenVisible) {
            readiness = nil
            guard phase == .active, model.screenVisible else { return }
            let result = await VaultReadiness.check()
            if !Task.isCancelled { readiness = result }
        }
    }

    private func recipientControls(_ status: VaultStatus) -> some View {
        Section("X-Wing recipient key") {
            LabeledContent("Recipient key generation") {
                Text(status.recipientGeneration.formatted())
            }
            if let previous = status.retiringGeneration {
                Text(
                    "At the last check, Pact retained recipient key generation \(previous.formatted())."
                )
            }
            Button("Verify recipient seed") { perform(.verifyRecipientSeed) }
            if model.verifiedSeed { Text("Recipient seed verified") }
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

extension PactCoreError {
    fileprivate var vaultMessage: LocalizedStringKey {
        switch self {
        case .unsupportedCapability:
            "Check your device passcode in Settings. Pact needs a protected Keychain on this iPhone."
        case .locked: "The vault is locked."
        case .cancelled: "The operation was cancelled."
        case .invalidEvidence: "The vault data failed verification."
        case .staleState: "The vault changed. Unlock it again."
        case .storageFailure: "Pact could not read or write the vault."
        case .malformedInput: "The vault data or label has an incorrect format."
        case .internalFailure: "Pact could not complete the operation."
        case .outcomeUnknown:
            "The change may be saved. Unlock the vault again to see the current state."
        }
    }
}
