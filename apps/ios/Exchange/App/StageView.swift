// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

private enum TrialMode { case contact, quorum, admission }

struct StageView: View {
    let model: StageModel
    @State private var rotating = false
    @State private var mode = TrialMode.contact

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(
                        "Development test. Compare devices in person. This test cannot approve a payment."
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
                if case .admission = model.step {
                    Button("Lock admission on this device") { model.end() }
                } else if model.step != .idle || model.busy {
                    Button("End test", role: .destructive) { model.end() }
                }
            }
            .navigationTitle("Pact Test")
            .onChange(of: model.generation) {
                rotating = false
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch model.step {
        case .idle:
            Text("Transfer test files through a trusted USB host. The host can keep copies.")
            Picker("Test", selection: $mode) {
                Text("Contact check").tag(TrialMode.contact)
                Text("Quorum").tag(TrialMode.quorum)
                Text("Second device").tag(TrialMode.admission)
            }
            if mode == .admission {
                AdmissionSetup(model: model)
            } else {
                Text(
                    "Keep the test apps open. Starting replaces the previous test key and routes. Signing can require two authorizations."
                )
                if mode == .quorum {
                    QuorumSetup(model: model)
                } else {
                    button("Start pairing", .start)
                }
            }
        case .admission(let view):
            AdmissionControls(model: model, snapshot: view)
        case .quorum(let trial, let step):
            QuorumView(model: model, trial: trial, step: step)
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
            rotate(expiry: nil)
            button("Check proposal and sign challenge", .update(.challenge(.paired)))
        case .proposal(let expiry):
            Text(
                "Copy the key proposal from out to their in. Put their challenge in this device’s in."
            )
            if let expiry { Deadline(expiry: expiry) }
            button("Check challenge and sign proof", .update(.prove(expiry: expiry)))
        case .challenge(let prior):
            Text("Copy the challenge from out to their in. Put their proof in this device’s in.")
            button("Verify proof and update contact key", .update(.accept(prior)))
        case .proof(let expiry):
            let current = model.generation
            Text(
                "Copy the proof from out to their in. Ask them to verify it. Pact cannot confirm delivery."
            )
            if let expiry { Deadline(expiry: expiry) }
            Button("I copied the proof") { model.didCopyProof(generation: current) }
        case .closedRequest:
            Text(
                "Updated the contact key. This request is closed. End this test on both devices and pair again."
            )
        case .blocked:
            Text(
                "Updated the contact key. Pact cannot export the saved reply again or recall an earlier copy."
            )
        case .waiting(let expiry, let updated):
            waiting(expiry: expiry, updated: updated)
        case .review(let text, let expiry):
            review(text, expiry: expiry)
            Text(
                "A verified key proposal closes this request. You cannot sign an answer after that."
            )
            button("Check proposal and sign challenge", .update(.challenge(.review)))
        case .sent(let approved):
            Text(approved ? "Signed a test contact check" : "Signed a decline")
            Text("Copy out to the other device’s in. This device cannot tell if it arrived.")
            button("Export saved reply again", .resend(approved))
            Text(
                "A verified key proposal blocks further exports of this reply. Pact cannot recall earlier copies."
            )
            button("Check proposal and sign challenge", .update(.challenge(.sent)))
        case .received(let text):
            Text(verbatim: text)
        }
    }

    @ViewBuilder
    private func waiting(expiry: UInt64, updated: Bool) -> some View {
        if updated {
            Text(
                "Put the reply exported before the update in this device’s in. The original deadline still applies."
            )
        } else {
            Text("Copy out to the other device’s in. Put its reply in this device’s in.")
        }
        Deadline(expiry: expiry)
        button("Verify their reply", .accept)
        if !updated {
            Text(
                "To test an offline reply, save their exported reply on the trusted host before you rotate."
            )
            rotate(expiry: expiry)
        }
    }

    private func rotate(expiry: UInt64?) -> some View {
        let current = model.generation
        return Button("Rotate test recipient key") { rotating = true }
            .alert("Rotate this test key?", isPresented: $rotating) {
                Button("Cancel", role: .cancel) {}
                Button("Rotate and sign proposal", role: .destructive) {
                    model.run(.update(.rotate(expiry: expiry)), generation: current)
                }
            } message: {
                Text(
                    "This replaces out. The previous X-Wing key can only receive for up to 24 hours. A restart, an uncertain clock or another rotation ends this period. The request deadline stays the same."
                )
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
        ContactApproval(text: text, expiry: expiry) {
            model.run(.reply(true), generation: current)
        }
        button("Decline test contact check", .reply(false))
            .buttonStyle(.bordered)
    }
}

struct ContactApproval: View {
    let text: String
    let expiry: UInt64
    let approve: () -> Void
    @State private var confirming = false

    var body: some View {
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
                    approve()
                }
                .privacyCover()
            }
    }
}

struct Deadline: View {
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
