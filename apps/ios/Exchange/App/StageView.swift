// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

struct StageView: View {
    let model: StageModel
    @State private var confirming = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(
                        "Development test. Use two devices in person. This test cannot approve a payment."
                    )
                }
                Section {
                    content
                }
                .disabled(model.busy)
                if model.busy {
                    ProgressView("Waiting for the operation")
                }
                if let problem = model.problem {
                    Text(problem)
                }
                if model.step != .idle || model.busy {
                    Button("End test", role: .destructive) { model.end() }
                }
            }
            .navigationTitle("Pact Test")
            .onChange(of: model.generation) { confirming = false }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch model.step {
        case .idle:
            Text(
                "Keep both test apps open. Leaving the app ends this pairing. Signing can require two authorizations."
            )
            Text("Transfer test files through a trusted USB host. The host can keep copies.")
            button("Start pairing", .start)
        case .offer:
            transfer("pairing offer")
            button("Read their offer", .compare)
        case .firstCode(let code):
            comparison(code, match: .introduce)
        case .introduction:
            transfer("introduction")
            button("Read their introduction", .inspect(android: false))
            Text(
                "If the other tester registered an Android confirmation key, supply the APK signer from your own trusted host. Fetching the revocation list shares this device’s network address with Google."
            )
            button("Fetch Google list and check Android key", .inspect(android: true))
        case .secondCode(let code):
            comparison(code, match: .pair)
        case .paired:
            Text("One device asks for a test contact check. The other reads the encrypted request.")
            button("Ask for a contact check", .request)
            button("Read their request", .review)
        case .waiting(let expiry):
            Text("Copy out to the other device’s in. Put its reply in this device’s in.")
            Deadline(expiry: expiry)
            button("Verify their reply", .accept)
        case .review(let text, let expiry):
            review(text, expiry: expiry)
        case .sent(let approved):
            Text(approved ? "Signed a test contact check" : "Signed a decline")
            Text("Copy out to the other device’s in. This device cannot tell if it arrived.")
        case .received(let text):
            Text(verbatim: text)
        }
    }

    private func button(_ label: String, _ action: Action) -> some View {
        let current = model.generation
        return Button(label) { model.run(action, generation: current) }
    }

    private func transfer(_ packet: String) -> some View {
        Text("Exchange the \(packet) by USB. On each device, copy out to the other device’s in.")
    }

    @ViewBuilder
    private func comparison(_ code: String, match: Action) -> some View {
        Text("Compare every character on both screens in person. End the test if anything differs.")
        Text(verbatim: code).font(.body.monospaced())
        button("The full codes match", match)
    }

    @ViewBuilder
    private func review(_ text: String, expiry: UInt64) -> some View {
        let current = model.generation
        Text(verbatim: text)
        Deadline(expiry: expiry)
        Text("The person who asked can show your approval to others").font(.headline)
        Text(
            """
            When you approve, this device signs your answer. The person who asked keeps the \
            signed answer. They can show it to other people, and those people can check that \
            this device signed it. Pact cannot take back a signed answer. Pact does not decide \
            whether a signed answer has a legal effect.
            """
        )
        Button("Confirm test contact check") { confirming = true }
            .buttonStyle(.borderedProminent)
            .sheet(isPresented: $confirming) {
                ConfirmCheck(text: text, expiry: expiry) {
                    confirming = false
                    model.run(.reply(true), generation: current)
                }
                .privacyCover()
            }
        button("Decline test contact check", .reply(false))
            .buttonStyle(.bordered)
    }
}

private struct Deadline: View {
    let expiry: UInt64

    var body: some View {
        let end = Date(timeIntervalSince1970: Double(expiry))
        Text("Deadline \(end.formatted(date: .abbreviated, time: .complete))")
        TimelineView(.periodic(from: .now, by: 1)) { clock in
            if clock.date < end {
                Text("Time left \(end, style: .timer)")
            } else {
                Text("The deadline has passed.")
            }
        }
    }
}

private struct ConfirmCheck: View {
    let text: String
    let expiry: UInt64
    let approve: () -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @State private var capture = ScreenCapture.unknown
    @State private var ready = false

    var body: some View {
        let visible = PrivacyCover.reason(scenePhase: phase, capture: capture) == nil
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                Text("Sign this contact check?").font(.title)
                Text(verbatim: text)
                Deadline(expiry: expiry)
                Button("Sign my approval of this contact check", action: approve)
                    .buttonStyle(.borderedProminent)
                    .disabled(!visible || !ready)
                Button("Cancel", role: .cancel) { dismiss() }.buttonStyle(.bordered)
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
