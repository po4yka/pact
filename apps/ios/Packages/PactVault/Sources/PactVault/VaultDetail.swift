// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import SwiftUI

struct VaultDetail: View {
    let model: VaultModel
    let status: VaultStatus
    let panel: VaultPanel
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var confirmingRotation = false
    @State private var confirmingData = false
    @State private var emphasized = true

    private var visible: Bool { phase == .active && model.screenVisible && model.status == status }

    var body: some View {
        Form {
            switch panel {
            case .name: nameControls
            case .data: dataControls
            case .incoming: recipientControls
            case .journal: VaultJournalView(model: model, status: status)
            }
        }
        .navigationTitle(Text(panel.title))
        .navigationBarTitleDisplayMode(.inline)
        .disabled(model.isBusy || !visible)
        .onChange(of: model.completed, initial: true) { emphasized = model.completed != nil }
        .onChange(of: visible) { endConfirmations() }
        .onChange(of: panel) { endConfirmations() }
        .onChange(of: model.status) { endConfirmations() }
    }

    @ViewBuilder private var nameControls: some View {
        Section {
            if !status.label.isEmpty {
                LabeledContent {
                    VaultName.display(status.label).privacySensitive()
                } label: {
                    Text(vaultText("Saved name"))
                }
            }
            ForEach(VaultName.allCases, id: \.self) { name in
                let selected = (model.draft ?? status.label) == name.rawValue
                Button {
                    model.selectName(name.rawValue)
                } label: {
                    HStack {
                        VaultName.display(name.rawValue)
                        Spacer()
                        if selected {
                            Image(systemName: "checkmark")
                                .foregroundStyle(.tint)
                                .accessibilityHidden(true)
                        }
                    }
                    .frame(minHeight: 44)
                    .contentShape(.rect)
                }
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        } footer: {
            Text(vaultText("This name helps you identify the vault on this device."))
        }
        .foregroundStyle(Color(uiColor: .label))
        nameActions
    }

    @ViewBuilder private var nameActions: some View {
        if model.operation == .saveName {
            ProgressView { Text(vaultText("Saving name")) }
        } else if let draft = model.draft {
            Section {
                if model.nameConflict {
                    Text(
                        vaultText(
                            "The saved name changed. Select a name again or use the saved name."
                        )
                    )
                } else {
                    Button {
                        perform(.setLabel(draft))
                    } label: {
                        Label {
                            Text(vaultText("Save name"))
                        } icon: {
                            Image(systemName: "checkmark")
                        }
                    }
                    .disabled(draft.isEmpty)
                }
                Button {
                    model.selectName(status.label)
                } label: {
                    Label {
                        Text(vaultText("Use saved name"))
                    } icon: {
                        Image(systemName: "arrow.uturn.backward")
                    }
                }
            } footer: {
                Text(
                    vaultText(
                        "The unsaved name is lost if the vault locks, for example when you leave this tab or the app."
                    )
                )
                .foregroundStyle(Color(uiColor: .label))
            }
        } else {
            completion(.saveName)
        }
    }

    @ViewBuilder private var dataControls: some View {
        keySummary(
            status.keyGeneration,
            explanation: vaultText(
                "The encryption key protects data on this device. Changing it keeps your saved data."
            )
        )
        if model.operation == .rotateData {
            ProgressView { Text(vaultText("Changing the encryption key")) }
        } else {
            Button {
                guard visible, !model.isBusy else { return }
                confirmingData = true
            } label: {
                Text(vaultText("Rotate encryption key"))
            }
            .alert(Text(vaultText("Rotate the encryption key?")), isPresented: $confirmingData) {
                Button(role: .cancel) {
                } label: {
                    Text(vaultText("Cancel"))
                }
                Button(vaultText("Rotate key")) { perform(.rotateDataKey) }
            } message: {
                Text(
                    vaultText(
                        "Pact encrypts the saved data with a new key. Your data stays. You cannot return to the previous key."
                    )
                )
            }
        }
        completion(.rotateData)
    }

    private func keySummary(_ generation: UInt64, explanation: LocalizedStringResource) -> some View
    {
        Section {
            Text(vaultText("Key version \(String(generation))"))
                .font(.headline)
                .monospacedDigit()
                .countTransition(generation, reduceMotion: reduceMotion)
                .accessibilityAddTraits(.isHeader)
            Text(explanation)
        } footer: {
            Text(
                vaultText(
                    "The number increases when you change the key."
                )
            )
            .foregroundStyle(Color(uiColor: .label))
        }
    }

    @ViewBuilder private var recipientControls: some View {
        keySummary(
            status.recipientGeneration,
            explanation: vaultText(
                "The recipient key opens incoming requests. A separate key protects stored data."
            )
        )
        if let previous = status.retiringGeneration {
            Text(
                vaultText(
                    "At the last check, Pact retained recipient key version \(String(previous))."
                )
            )
            .font(.callout)
        }
        Section {
            if model.operation == .verifyRecipient {
                ProgressView { Text(vaultText("Checking recipient key storage")) }
            } else {
                Button {
                    perform(.verifyRecipientSeed)
                } label: {
                    Text(vaultText("Check recipient key storage"))
                }
                if model.verifiedSeed {
                    Text(vaultText("The stored recipient key matches this vault.")).font(.callout)
                }
            }
            if model.operation == .rotateRecipient {
                ProgressView { Text(vaultText("Changing the recipient key")) }
            } else {
                rotationButton
            }
            completion(.rotateRecipient)
        }
    }

    private func endConfirmations() {
        confirmingRotation = false
        confirmingData = false
    }

    private var rotationButton: some View {
        Button {
            guard visible, !model.isBusy else { return }
            confirmingRotation = true
        } label: {
            Text(vaultText("Rotate recipient key"))
        }
        .alert(Text(vaultText("Rotate the recipient key?")), isPresented: $confirmingRotation) {
            Button(role: .cancel) {
            } label: {
                Text(vaultText("Cancel"))
            }
            Button(role: .destructive) {
                guard panel == .incoming else { return }
                perform(.rotateRecipientSeed)
            } label: {
                Text(vaultText("Rotate key"))
            }
        } message: {
            Text(
                vaultText(
                    "The previous key can only receive requests for up to 24 hours. A restart, an uncertain clock or another rotation ends this period immediately. After that, Pact cannot open requests for the previous key."
                )
            )
        }
    }

    @ViewBuilder private func completion(_ action: VaultOperation) -> some View {
        if model.completed == action, let message = action.message {
            Label {
                Text(message)
            } icon: {
                Image(systemName: "checkmark.circle")
            }
            .font(.callout)
            .listRowBackground(
                Color.primary.opacity(emphasized || reduceMotion ? 0.06 : 0)
                    .animation(
                        PactMotion.fastEffects.animation(reduceMotion: reduceMotion),
                        value: emphasized
                    )
            )
        }
    }

    private func perform(_ action: VaultAction) {
        guard visible else { return }
        model.start(action)
    }
}
