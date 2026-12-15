// SPDX-License-Identifier: MPL-2.0

internal import Foundation
internal import PactCoreFFI
public import SwiftUI

/// The controls for the local encrypted vault.
public struct VaultScreen: View {
    private let model: VaultModel
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var confirmingRotation = false
    @State private var readiness: VaultReadiness?

    /// Shows the vault session from the composition root.
    public init(model: VaultModel) {
        self.model = model
    }

    /// Shows only actions that apply to the current view state.
    public var body: some View {
        Group {
            if let status = model.status {
                settings(status)
                    .transition(
                        AsymmetricTransition(
                            insertion: OpacityTransition(),
                            removal: IdentityTransition()
                        )
                    )
            } else {
                access
            }
        }
        .animation(
            reduceMotion || model.status == nil ? nil : .smooth(duration: 0.2),
            value: model.status != nil
        )
        .navigationTitle("Vault")
        .toolbar {
            if model.status != nil || model.isBusy {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        model.lock()
                    } label: {
                        Image(systemName: "lock")
                            .symbolRenderingMode(.monochrome)
                            .foregroundStyle(Color(uiColor: .label))
                    }
                    .accessibilityLabel("Lock vault")
                }
            }
        }
        .task(id: visible && model.status == nil && !model.isBusy) {
            guard model.status == nil, !model.isBusy else { return }
            await refresh(retry: false)
        }
        .disabled(!visible)
        .onChange(of: visible) { confirmingRotation = false }
        .onChange(of: model.status) { confirmingRotation = false }
        .onChange(of: model.error) {
            if let error = model.error, visible { announce(error.vaultMessage) }
        }
        .onChange(of: model.completed) {
            if let result = model.completed?.message, visible { announce(result) }
        }
        .sensoryFeedback(trigger: model.completed) {
            guard visible, model.completed != nil, model.error == nil else { return nil }
            return .success
        }
        .sensoryFeedback(trigger: model.error) {
            guard visible, let error = model.error else { return nil }
            return error == .cancelled || error == .outcomeUnknown ? .warning : .error
        }
    }

    private var visible: Bool { phase == .active && model.screenVisible }

    private func announce(_ message: LocalizedStringResource) {
        AccessibilityNotification.Announcement(String(localized: message)).post()
    }

    private var access: some View {
        let entry: VaultEntry?
        if case .access(let opening) = model.operation {
            entry = opening
        } else {
            entry = model.entry
        }
        return VaultAccess(
            entry: entry,
            checking: model.checking,
            failure: model.error,
            readiness: readiness,
            perform: { next in
                guard next == model.entry else { return }
                perform(next == .unlock ? .unlock : .create)
            },
            retry: { Task { await refresh() } },
            opening: model.isBusy
        )
    }

    private func refresh(retry: Bool = true) async {
        guard visible else { return }
        let result = await VaultReadiness.check()
        guard !Task.isCancelled, visible else { return }
        readiness = result
        if retry || model.error == nil { await model.checkEntry() }
    }

    private func settings(_ status: VaultStatus) -> some View {
        Form {
            nameControls(status)
            Section {
                Text("This key protects data on this device. Changing it keeps your saved data.")
                LabeledContent("Encryption key generation") {
                    Text(status.keyGeneration.formatted()).monospacedDigit().foregroundStyle(
                        .primary
                    )
                }
                if model.operation == .rotateData {
                    ProgressView("Changing the encryption key")
                } else {
                    Button("Rotate encryption key") { perform(.rotateDataKey) }
                }
                completion(.rotateData)
            } header: {
                Label("Stored data", systemImage: "externaldrive").foregroundStyle(.primary)
            }
            recipientControls(status)
        }
        .disabled(model.isBusy)
    }

    private func nameControls(_ status: VaultStatus) -> some View {
        let hasPreset = ["Personal", "Work", "Family"].contains(status.label)
        let selection = Binding(get: { model.draft ?? status.label }, set: model.selectName)
        return Section {
            Picker("Name", selection: selection) {
                if !hasPreset {
                    Text(status.label.isEmpty ? "Choose a name" : "Saved name")
                        .tag(status.label)
                }
                Text("Personal").tag("Personal")
                Text("Work").tag("Work")
                Text("Family").tag("Family")
            }
            .tint(.primary)
            if !status.label.isEmpty && !hasPreset {
                LabeledContent("Saved name") { Text(verbatim: status.label) }
            }
            if model.nameConflict {
                Text("The saved name changed. Select a name again or use the saved name.")
                Button("Use saved name") { model.selectName(status.label) }
            } else if model.operation == .saveName {
                ProgressView("Saving name")
            } else if let draft = model.draft {
                Button("Save name") { perform(.setLabel(draft)) }
                    .disabled(draft.isEmpty)
                Text("Leaving the vault discards the unsaved name.").font(.callout)
            } else {
                completion(.saveName)
            }
        } header: {
            Label("Vault name", systemImage: "tag").foregroundStyle(.primary)
        }
    }

    private func recipientControls(_ status: VaultStatus) -> some View {
        Section {
            Text("The recipient key opens incoming messages. A separate key protects stored data.")
            LabeledContent("Recipient key generation") {
                Text(status.recipientGeneration.formatted()).monospacedDigit().foregroundStyle(
                    .primary
                )
            }
            if let previous = status.retiringGeneration {
                Text(
                    "At the last check, Pact retained recipient key generation \(previous.formatted())."
                )
                .font(.callout)
            }
            if model.operation == .verifyRecipient {
                ProgressView("Checking recipient key storage")
            } else {
                Button("Check recipient key storage") { perform(.verifyRecipientSeed) }
                if model.verifiedSeed {
                    Text("The stored recipient key matches this vault.").font(.callout)
                }
            }
            if model.operation == .rotateRecipient {
                ProgressView("Changing the recipient key")
            } else {
                rotationButton(status)
            }
            completion(.rotateRecipient)
        } header: {
            Label("Incoming messages", systemImage: "envelope").foregroundStyle(.primary)
        }
    }

    private func rotationButton(_ status: VaultStatus) -> some View {
        Button("Rotate recipient key") {
            guard visible, !model.isBusy else { return }
            confirmingRotation = true
        }
        .alert("Rotate recipient key?", isPresented: $confirmingRotation) {
            Button("Cancel", role: .cancel) {}
            Button("Rotate key", role: .destructive) {
                guard model.status == status else { return }
                perform(.rotateRecipientSeed)
            }
        } message: {
            Text(
                """
                Pact can open messages for the previous key for up to 24 hours. \
                The previous key can only receive messages. A restart, an uncertain \
                clock or another rotation ends this period immediately. After that \
                Pact cannot open messages for the previous key.
                """
            )
        }
    }

    private func completion(_ action: VaultOperation) -> some View {
        Group {
            if model.completed == action, let message = action.message {
                Text(message).font(.callout)
                    .transition(.opacity)
            }
        }
        .animation(reduceMotion ? nil : .smooth(duration: 0.18), value: model.completed)
    }

    private func perform(_ action: VaultAction) {
        guard visible else { return }
        model.start(action)
    }
}

extension VaultOperation {
    fileprivate var message: LocalizedStringResource? {
        switch self {
        case .access: nil
        case .saveName: "Vault name saved."
        case .rotateData: "Encryption key changed."
        case .rotateRecipient: "Recipient key changed."
        case .verifyRecipient: "The stored recipient key matches this vault."
        }
    }
}
