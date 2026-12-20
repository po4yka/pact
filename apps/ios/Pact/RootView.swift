// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactAbout
import PactCoreFFI
import PactDesign
#if DEBUG
    import PactRequests
#endif
import PactVault
import SwiftUI

enum RootTab: Hashable {
    case about, vault, requests, contacts

    mutating func select(_ next: Self, vault: VaultModel) {
        if self == .vault && next != self { vault.lock() }
        self = next
    }
}

/// The app stores no navigation path and no private view state between launches.
struct RootView: View {
    let vault: VaultModel
    let approvals: any ApprovalService
    #if DEBUG
        var trial: TrialSessionHolder?
    #endif
    @State private var tab = RootTab.vault
    @State private var replyExercise = false
    @State private var codeExercise = false

    var body: some View {
        let selection = Binding(get: { tab }) { next in
            if next != .contacts { codeExercise = false }
            if next != .requests { replyExercise = false }
            tab.select(next, vault: vault)
        }
        TabView(selection: selection) {
            Tab("Vault", systemImage: "lock", value: RootTab.vault) {
                VaultScreen(model: vault) { exercise in
                    replyExercise = exercise == .replies
                    codeExercise = exercise == .codes
                    selection.wrappedValue = exercise == .codes ? .contacts : .requests
                }
            }
            Tab("Requests", systemImage: "tray", value: RootTab.requests) { requestsRoot }
            Tab("Contacts", systemImage: "person.2", value: RootTab.contacts) {
                #if DEBUG
                    if let trial, trial.session?.saved != nil, !codeExercise {
                        TrialRequestsArea(
                            trial: trial,
                            showRequests: { selection.wrappedValue = .requests }
                        )
                    } else {
                        ContactPractice()
                    }
                #else
                    ContactPractice()
                #endif
            }
            Tab("About", systemImage: "info.circle", value: RootTab.about) { AboutFlow() }
        }
        .environment(\.hapticFeedbackEnabled, vault.hapticsEnabled)
        #if DEBUG
            .environment(
                \.archiveHaptics,
                Binding(get: { vault.hapticsEnabled }, set: { vault.hapticsEnabled = $0 })
            )
            .onChange(of: RequestPreparation.shared.pending, initial: true) { _, open in
                guard open else { return }
                RequestPreparation.shared.pending = false
                guard let trial, !trial.captured else { return }
                replyExercise = false
                selection.wrappedValue = .requests
            }
            .onOpenURL { url in
                guard url.isFileURL, let trial, !trial.captured else { return }
                if trial.session == nil { trial.prepare() }
                replyExercise = false
                codeExercise = false
                selection.wrappedValue =
                    url.pathExtension.lowercased() == "pactinvite" ? .contacts : .requests
                trial.session?.saved?.receive(url)
            }
        #endif
    }

    /// The practice. A debug build with the fake core can show a request
    /// screen instead, for the UI tests.
    @ViewBuilder private var requestsRoot: some View {
        #if DEBUG
            if replyExercise {
                RequestPractice()
            } else if let layout = UITestAuditProbeLayout.layout(
                arguments: ProcessInfo.processInfo.arguments
            ) {
                UITestAuditProbe(layout: layout)
            } else if let screen = UITestRequestLaunch.screen(
                arguments: ProcessInfo.processInfo.arguments
            ) {
                UITestRequestRoot(screen: screen, approvals: approvals)
            } else if let trial {
                TrialRequestsArea(trial: trial)
            } else {
                RequestPractice()
            }
        #else
            RequestPractice()
        #endif
    }
}
