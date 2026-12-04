// SPDX-License-Identifier: MPL-2.0

internal import PactCoreFFI
public import SwiftUI

/// The controls for the local encrypted vault.
public struct VaultScreen: View {
    private let model: VaultModel
    @Environment(\.scenePhase) private var phase

    /// Shows the vault session from the composition root.
    public init(model: VaultModel) {
        self.model = model
    }

    /// Shows only actions that apply to the current view state.
    public var body: some View {
        Form {
            if let status = model.status {
                Section("Local vault") {
                    LabeledContent("Key generation") { Text(status.keyGeneration.formatted()) }
                    if !status.label.isEmpty {
                        LabeledContent("Saved label") { Text(verbatim: status.label) }
                    }
                    Menu("Set vault label") {
                        Button("Personal") { perform(.setLabel("Personal")) }
                        Button("Work") { perform(.setLabel("Work")) }
                        Button("Family") { perform(.setLabel("Family")) }
                    }
                }
                .disabled(model.isBusy)
                Section {
                    Button("Rotate data encryption key") { perform(.rotateDataKey) }
                    Button("Verify recipient seed") { perform(.verifyRecipientSeed) }
                    if model.verifiedSeed { Text("Recipient seed verified") }
                }
                .disabled(model.isBusy)
            } else if !model.isBusy {
                Section {
                    Button("Unlock vault") { perform(.unlock) }
                    Button("Create vault") { perform(.create) }
                }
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
    }

    private func perform(_ action: VaultAction) {
        guard phase == .active else { return }
        model.start(action)
    }
}

extension PactCoreError {
    fileprivate var vaultMessage: LocalizedStringKey {
        switch self {
        case .unsupportedCapability: "This device cannot provide the required key protection."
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
