// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import SwiftUI

enum VaultPanel: Hashable, CaseIterable {
    case name, data, incoming, journal

    var title: LocalizedStringResource {
        switch self {
        case .name: vaultText("Vault name")
        case .data: vaultText("Stored data")
        case .journal: vaultText("Local journal")
        case .incoming: vaultText("Key for incoming requests")
        }
    }

    var icon: String {
        switch self {
        case .name: "tag"
        case .data: "externaldrive"
        case .incoming: "envelope"
        case .journal: "book.closed"
        }
    }
}

struct VaultOverview: View {
    @Bindable var model: VaultModel
    let status: VaultStatus
    @Environment(\.horizontalSizeClass) private var windowClass
    @State private var width: CGFloat?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var selection: VaultPanel?
    /// Both columns start visible, so that a regular-width window shows the overview list.
    @State private var columns = NavigationSplitViewVisibility.all
    /// A split view that collapses at runtime shows the overview list, not a panel.
    @State private var compactColumn = NavigationSplitViewColumn.sidebar

    static let recoveryMessage = vaultText(
        "Vault checked. Review the current values. Pact did not repeat the change."
    )

    /// The size class of the layout. A regular-width window that is too narrow for two columns
    /// uses the compact stack (``PactLayout/splitMinimumWidth``).
    private var sizeClass: UserInterfaceSizeClass? {
        guard windowClass == .regular else { return windowClass }
        return (width ?? .infinity) >= PactLayout.splitMinimumWidth ? .regular : .compact
    }

    var body: some View {
        split
            .environment(\.horizontalSizeClass, sizeClass)
            .onGeometryChange(for: CGFloat.self) {
                $0.size.width
            } action: {
                width = $0
            }
    }

    private var split: some View {
        NavigationSplitView(
            columnVisibility: Binding {
                columns
            } set: {
                columns = $0
            },
            preferredCompactColumn: Binding {
                compactColumn
            } set: {
                compactColumn = $0
            }
        ) {
            List(selection: $selection) {
                profile
                if model.checkedLastChange {
                    Text(Self.recoveryMessage).font(.callout)
                }
                Section {
                    ForEach(VaultPanel.allCases, id: \.self) { panel in
                        NavigationLink(value: panel) { row(panel) }
                            .listRowInsets(.horizontal, sidebarInset)
                    }
                }
                preferences
            }
            .listStyle(.insetGrouped)
            .navigationTitle(Text(vaultText("Vault")))
            .toolbar {
                if sizeClass == .regular {
                    ToolbarItem(placement: .principal) {
                        Text(vaultText("Vault")).font(.headline)
                            .foregroundStyle(Color(uiColor: .label))
                    }
                } else {
                    ToolbarItem(placement: .topBarTrailing) { LockVaultButton(model: model) }
                }
            }
            .navigationSplitViewColumnWidth(min: 300, ideal: 360, max: 440)
        } detail: {
            VaultDetail(model: model, status: status, panel: selection ?? .name)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) { LockVaultButton(model: model) }
                }
        }
        .navigationSplitViewStyle(.balanced)
    }

    private var sidebarInset: CGFloat? { sizeClass == .regular ? 16 : nil }

    private var profile: some View {
        VStack(spacing: 8) {
            SplitDisc(stage: 0)
                .frame(width: 100, height: 100)
                .transaction { $0.animation = nil }
            VaultName.display(status.label)
                .font(.title2.bold())
                .privacySensitive()
                .accessibilityAddTraits(.isHeader)
            Text(vaultText("Open on this device")).font(.subheadline)
        }
        .multilineTextAlignment(.center)
        .padding(.top, sizeClass == .compact ? 15 : 0)
        .frame(maxWidth: .infinity)
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
    }

    private func row(_ panel: VaultPanel) -> some View {
        HStack(spacing: 14) {
            Image(systemName: panel.icon)
                .frame(width: 24)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(panel.title).font(.headline)
                switch panel {
                case .name:
                    if model.draft != nil {
                        Text(vaultText("Unsaved change")).font(.subheadline)
                    }
                case .journal:
                    Text(status.journal == nil ? vaultText("Not prepared") : vaultText("Prepared"))
                        .font(.subheadline)
                case .data: generation(status.keyGeneration)
                case .incoming: generation(status.recipientGeneration)
                }
            }
            .padding(.vertical, 4)
            .fixedSize(horizontal: false, vertical: true)
        }
        .frame(minHeight: 44)
        .accessibilityElement(children: .combine)
    }

    private func generation(_ number: UInt64) -> some View {
        Text(vaultText("Key generation \(number.formatted())"))
            .font(.subheadline)
            .monospacedDigit()
            .countTransition(number, reduceMotion: reduceMotion)
    }

    private var preferences: some View {
        Section {
            Toggle(isOn: $model.hapticsEnabled) {
                Label {
                    Text(vaultText("Haptic feedback"))
                } icon: {
                    Image(systemName: "waveform")
                }
            }
            .tint(.accentColor)
            .frame(minHeight: 44)
            .listRowInsets(.horizontal, sidebarInset)
        } header: {
            Text(vaultText("Preferences"))
                .foregroundStyle(Color(uiColor: .label))
                .listRowInsets(.horizontal, sidebarInset)
        } footer: {
            Text(vaultText("This setting applies until you restart Pact."))
                .foregroundStyle(Color(uiColor: .label))
                .listRowInsets(.horizontal, sidebarInset)
        }
    }
}

enum VaultName: String, CaseIterable {
    case personal = "Personal"
    case work = "Work"
    case family = "Family"

    static func display(_ name: String) -> Text {
        switch VaultName(rawValue: name) {
        case .personal: Text(vaultText("Personal"))
        case .work: Text(vaultText("Work"))
        case .family: Text(vaultText("Family"))
        case nil: name.isEmpty ? Text(vaultText("My vault")) : Text(verbatim: name)
        }
    }
}
