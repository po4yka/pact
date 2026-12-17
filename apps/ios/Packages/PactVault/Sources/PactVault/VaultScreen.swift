// SPDX-License-Identifier: MPL-2.0

internal import Foundation
internal import PactCoreFFI
internal import PactDesign
public import SwiftUI

/// The controls for the local encrypted vault.
public struct VaultScreen: View {
    private let model: VaultModel
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var readiness: VaultReadiness?

    /// Shows the vault session from the composition root.
    public init(model: VaultModel) {
        self.model = model
    }

    /// Shows only actions that apply to the current view state.
    public var body: some View {
        Group {
            if let status = model.status {
                VaultOverview(model: model, status: status)
                    .transition(
                        AsymmetricTransition(
                            insertion: OpacityTransition(),
                            removal: IdentityTransition()
                        )
                    )
            } else {
                NavigationStack {
                    access
                        .navigationTitle(Text(vaultText("Vault")))
                        .toolbar {
                            if model.isBusy {
                                ToolbarItem(placement: .topBarTrailing) {
                                    LockVaultButton(model: model)
                                }
                            }
                        }
                }
                .transition(.identity)
            }
        }
        .animation(
            model.status == nil ? nil : PactMotion.effects.animation(reduceMotion: reduceMotion),
            value: model.status != nil
        )
        .background(Color(uiColor: .systemGroupedBackground).ignoresSafeArea())
        .task(id: visible && model.status == nil && !model.isBusy) {
            guard model.status == nil, !model.isBusy else { return }
            await refresh(retry: false)
        }
        .disabled(!visible)
        .onChange(of: model.error) {
            if let error = model.error, visible { announce(error.vaultMessage) }
        }
        .onChange(of: model.completed) {
            if model.checkedLastChange, visible {
                announce(VaultOverview.recoveryMessage)
            } else if let result = model.completed?.message, visible {
                announce(result)
            }
        }
        .sensoryFeedback(trigger: model.completed) {
            guard visible, model.hapticsEnabled, !model.checkedLastChange, model.completed != nil,
                model.error == nil
            else { return nil }
            return .success
        }
        .sensoryFeedback(trigger: model.error) {
            guard visible, model.hapticsEnabled, let error = model.error, error != .cancelled else {
                return nil
            }
            return error == .outcomeUnknown ? .warning : .error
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
                guard visible, next == model.entry else { return }
                model.start(next == .unlock ? .unlock : .create)
            },
            retry: { Task { await refresh() } },
            opening: model.isBusy,
            signInCancelled: model.signInCancelled,
            presentedDisc: model.presentedDisc,
            onDiscAppearance: model.markDiscPresented
        )
    }

    private func refresh(retry: Bool = true) async {
        guard visible else { return }
        let result = await VaultReadiness.check()
        guard !Task.isCancelled, visible else { return }
        readiness = result
        let tryUnlock = retry && (model.error == .outcomeUnknown || model.error == .cancelled)
        if retry || model.error == nil { await model.checkEntry() }
        if tryUnlock, visible, !Task.isCancelled, model.entry == .unlock,
            !result.authentication.requiresAction
        {
            model.start(.unlock)
        }
    }
}

struct LockVaultButton: View {
    let model: VaultModel
    var body: some View {
        Button {
            model.lockManually()
        } label: {
            Image(systemName: "lock")
                .symbolRenderingMode(.monochrome)
                .foregroundStyle(Color(uiColor: .label))
        }
        .accessibilityLabel(Text(vaultText("Lock vault")))
    }
}

extension VaultOperation {
    var message: LocalizedStringResource? {
        switch self {
        case .access: nil
        case .saveName: vaultText("Vault name saved.")
        case .rotateData: vaultText("Encryption key changed.")
        case .rotateRecipient: vaultText("Recipient key changed.")
        case .verifyRecipient: vaultText("The stored recipient key matches this vault.")
        }
    }
}
