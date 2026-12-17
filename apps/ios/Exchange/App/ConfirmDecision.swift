// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// A vote, a permission change or a contact approval repeats the reviewed terms in its own scene cover.
struct ConfirmDecision: View {
    let label: String
    let text: String
    var expiry: UInt64?
    let approve: () -> Void
    @State private var confirming = false

    var body: some View {
        DecisionButton(label: label, expiry: expiry) { confirming = true }
            .buttonStyle(.borderedProminent)
            .sheet(isPresented: $confirming) {
                ConfirmCheck(label: label, text: text, expiry: expiry) {
                    confirming = false
                    approve()
                }
                .privacyCover()
            }
    }
}

private struct ConfirmCheck: View {
    let label: String
    let text: String
    let expiry: UInt64?
    let approve: () -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @State private var capture = ScreenCapture.unknown
    @State private var ready = false

    var body: some View {
        let visible = PrivacyCover.reason(scenePhase: phase, capture: capture) == nil
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Text(label).font(.title)
                Text(verbatim: text)
                if let expiry { Deadline(expiry: expiry) }
                DecisionButton(label: label, expiry: expiry) {
                    guard ready, PrivacyCover.reason(scenePhase: phase, capture: capture) == nil
                    else {
                        return
                    }
                    approve()
                }
                .buttonStyle(.borderedProminent)
                .disabled(!visible || !ready)
                Button("Cancel", role: .cancel) { dismiss() }
                    .buttonStyle(.bordered)
                    .tint(Color(uiColor: .label))
            }
            .padding()
        }
        .background { SceneCaptureObserver { capture = $0 } }
        .task(id: visible) {
            ready = false
            guard visible else { return }
            do {
                try await Task.sleep(for: .seconds(1))
                if !Task.isCancelled { ready = true }
            } catch { return }
        }
    }
}
