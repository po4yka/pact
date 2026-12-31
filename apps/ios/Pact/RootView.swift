// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactAbout
import PactCoreFFI
import PactDesign
import PactHandover
import PactRequests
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
        @State private var importNotice: String?
        @Environment(\.scenePhase) private var scenePhase
    #endif
    @State private var tab = RootTab.vault
    @State private var practiceOrigin = RootTab.vault
    @State private var replyExercise = false
    @State private var codeExercise = false

    @State private var showingAbout = false
    @Environment(\.openURL) private var openURL

    private var trialEnabled: Bool {
        #if DEBUG
            trial != nil
        #else
            false
        #endif
    }

    private var mode: String {
        if trialEnabled {
            return String(localized: "Trial mode. Open Contacts to pair or resume a test exchange.")
        }
        return String(
            localized:
                "Local mode. Try a sample reply. You can preview drafts, but you cannot send them."
        )
    }

    var body: some View {
        let selection = Binding(get: { tab }) { next in
            if next != .contacts { codeExercise = false }
            if next != .requests { replyExercise = false }
            if !replyExercise && !codeExercise { practiceOrigin = .vault }
            tab.select(next, vault: vault)
        }
        let practice: (WelcomePractice) -> Void = { exercise in
            if tab == .about || tab == .vault { practiceOrigin = tab }
            replyExercise = exercise == .replies
            codeExercise = exercise == .codes
            selection.wrappedValue = exercise == .codes ? .contacts : .requests
        }
        TabView(selection: selection) {
            Tab("Vault", systemImage: "lock", value: RootTab.vault) {
                VaultScreen(model: vault, mode: mode, practice: practice)
            }
            Tab(
                trialEnabled ? "Requests" : "Examples",
                systemImage: trialEnabled ? "tray" : "text.bubble",
                value: RootTab.requests
            ) { requestsRoot }
            Tab(
                trialEnabled ? "Contacts" : "Codes",
                systemImage: trialEnabled ? "person.2" : "number",
                value: RootTab.contacts
            ) {
                #if DEBUG
                    if let trial, !codeExercise {
                        TrialRequestsArea(
                            trial: trial,
                            showRequests: { selection.wrappedValue = .requests }
                        )
                    } else {
                        ContactPractice(
                            finish: finishPractice,
                            openContacts: contactsAction,
                            next: { practice(.replies) }
                        )
                    }
                #else
                    ContactPractice(
                        finish: finishPractice,
                        openContacts: contactsAction,
                        next: { practice(.replies) }
                    )
                #endif
            }
            Tab("Settings", systemImage: "gearshape", value: RootTab.about) {
                settings(practice: practice)
            }
        }
        .environment(\.hapticFeedbackEnabled, vault.hapticsEnabled)
        .environment(\.pairingAvailable, trialEnabled)
        #if DEBUG
            .environment(
                \.archiveHaptics,
                Binding(get: { vault.hapticsEnabled }, set: { vault.hapticsEnabled = $0 })
            )
            .onChange(of: RequestPreparation.shared.pending, initial: true) { _, open in
                guard open else { return }
                RequestPreparation.shared.pending = false
                guard let trial, !trial.captured else { return }
                showingAbout = false
                replyExercise = false
                selection.wrappedValue = .requests
            }
            .onOpenURL { open($0, in: selection) }
            .onChange(of: scenePhase, initial: true) { _, phase in
                guard phase == .active, let file = SharedCapsule.file,
                    trial?.receiveShared(file) == true
                else { return }
                showingAbout = false
                replyExercise = false
                codeExercise = false
                selection.wrappedValue = .requests
            }
            .alert(
                "Open again",
                isPresented: Binding(
                    get: { importNotice != nil },
                    set: { if !$0 { importNotice = nil } }
                )
            ) {
                Button("Close", role: .cancel) { importNotice = nil }
            } message: {
                Text(verbatim: importNotice ?? "")
            }
        #endif
    }

    private func finishPractice() {
        codeExercise = false
        replyExercise = false
        tab.select(practiceOrigin, vault: vault)
        practiceOrigin = .vault
    }

    #if DEBUG
        private func open(_ url: URL, in selection: Binding<RootTab>) {
            guard url.isFileURL, let trial else { return }
            showingAbout = false
            replyExercise = false
            codeExercise = false
            importNotice = nil
            switch trial.receive(url) {
            case .contacts: selection.wrappedValue = .contacts
            case .requests: selection.wrappedValue = .requests
            case .needsLock:
                selection.wrappedValue = .requests
                importNotice = String(
                    localized: "Set a screen lock, then open the shared item again."
                )
            case .unavailable:
                importNotice = String(
                    localized:
                        "Pact could not open this item. Stop screen recording if active, then open the item again."
                )
            }
        }
    #endif

    private var contactsAction: (() -> Void)? {
        guard trialEnabled else { return nil }
        return {
            codeExercise = false
            practiceOrigin = .vault
        }
    }

    private var requestsAction: (() -> Void)? {
        guard trialEnabled else { return nil }
        return {
            replyExercise = false
            practiceOrigin = .vault
        }
    }

    /// The setting of the biometric key of the trial path (ADR-054).
    @ViewBuilder private var biometricKeyLink: some View {
        #if DEBUG
            if trialEnabled {
                NavigationLink("Biometric key") { BiometricKeySettings() }
            }
        #endif
    }

    private func settings(practice: @escaping (WelcomePractice) -> Void) -> some View {
        @Bindable var vault = vault
        return NavigationStack {
            List {
                Section {
                    Text(verbatim: mode)
                    Toggle(isOn: $vault.hapticsEnabled) {
                        Text("Haptic feedback")
                        Text("This setting applies until you restart Pact.")
                    }
                    if trialEnabled {
                        Button("System settings for Pact") {
                            if let url = URL(string: UIApplication.openSettingsURLString) {
                                openURL(url)
                            }
                        }
                    }
                    biometricKeyLink
                }
                Section("Practice") {
                    WelcomeReplay(practice: practice)
                    Button("Compare sample codes") { practice(.codes) }
                    Button("Read a sample reply") { practice(.replies) }
                }
                PhoneLossGuide(trial: trialEnabled) {
                    codeExercise = false
                    tab.select(.contacts, vault: vault)
                }
                NavigationLink("Diagnostics") { VaultDiagnostics(trial: trialEnabled) }
                Button("About Pact") { showingAbout = true }
            }
            .navigationTitle("Settings")
            .sheet(isPresented: $showingAbout) {
                AboutFlow()
                    .safeAreaInset(edge: .bottom) {
                        Button("Done") { showingAbout = false }
                            .buttonStyle(.borderedProminent)
                            .tint(Color(uiColor: .label))
                            .foregroundStyle(Color(uiColor: .systemBackground))
                            .controlSize(.large)
                    }
            }
        }
    }

    /// The practice. A debug build with the fake core can show a request
    /// screen instead, for the UI tests.
    @ViewBuilder private var requestsRoot: some View {
        #if DEBUG
            if replyExercise {
                RequestPractice(
                    finish: finishPractice,
                    openRequests: requestsAction
                )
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
                RequestPractice(
                    finish: finishPractice,
                    openRequests: requestsAction
                )
            }
        #else
            RequestPractice(finish: finishPractice, openRequests: requestsAction)
        #endif
    }
}
