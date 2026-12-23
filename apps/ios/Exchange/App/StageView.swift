// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import SwiftUI

private enum TrialMode { case contact, quorum, admission }

struct StageView: View {
    let model: StageModel
    @State private var mode = TrialMode.contact
    @State private var ending = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(
                        "Development test. Compare devices in person. This test cannot approve a payment."
                    )
                }
                let phase = model.comparisonPhase
                if let phase, phase != .ready || mode == .contact {
                    ComparisonHeader(phase: phase, progress: model.progress)
                }
                if let problem = model.problem {
                    Text(verbatim: problem)
                }
                if model.busy {
                    if phase != .working {
                        OperationProgress(progress: model.progress)
                    }
                } else if phase == .paused {
                    let current = model.generation
                    Button("Show the current code") { model.showCurrentCode(generation: current) }
                } else if phase != .unavailable {
                    Section { content }
                }
                endAction(comparing: phase == .first || phase == .second)
            }
            .navigationTitle("Pact Test")
            .alert("End the test?", isPresented: $ending) {
                Button("End test", role: .destructive) { model.end() }
                Button("Continue the test", role: .cancel) {}
            } message: {
                Text("The unfinished exchange ends. Everyone in the test must then start again.")
            }
        }
    }

    /// Different codes end the test at once. Each other end asks first.
    @ViewBuilder
    private func endAction(comparing: Bool) -> some View {
        if case .admission = model.step {
            Button("Lock admission on this device") { model.end() }
        } else if model.step != .idle || model.busy {
            Button(role: .destructive) {
                if comparing { model.end() } else { ending = true }
            } label: {
                Text(comparing ? "Codes differ. End test" : "End test")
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
                    "Keep the test apps open. Starting replaces the previous test key and connections. Signing can require two authorizations."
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
            transfer(
                "Exchange the pairing offer by USB. On each device, copy the “out” file to the other device as its “in” file."
            )
            button("Read their offer", .compare)
        case .firstCode(let code):
            comparison(code, match: .introduce)
        case .introduction:
            transfer(
                "Exchange the introduction by USB. On each device, copy the “out” file to the other device as its “in” file."
            )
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
            button("Check key offer and sign challenge", .update(.challenge(.paired)))
        case .proposal(let expiry):
            Text(
                "Copy the key offer from the “out” file to them as their “in” file. Put their challenge on this device as the “in” file."
            )
            if let expiry { Deadline(expiry: expiry) }
            button("Check challenge and sign proof", .update(.prove(expiry: expiry)))
        case .challenge(let prior):
            Text(
                "Copy the challenge from the “out” file to them as their “in” file. Put their proof on this device as the “in” file."
            )
            button("Verify proof and update contact key", .update(.accept(prior)))
        case .proof(let expiry):
            let current = model.generation
            Text(
                "Copy the proof from the “out” file to them as their “in” file. Ask them to verify it. Pact cannot confirm delivery."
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
            DisclosureGroup("Contact key update") {
                Text(
                    "A verified key offer closes this request. You cannot sign an answer after that."
                )
                button("Check key offer and sign challenge", .update(.challenge(.review)))
            }
        case .sent(let approved):
            if approved {
                Text("Signed a confirmation of the test contact check")
            } else {
                Text("Signed a decline")
            }
            Text(
                "Copy the “out” file to the other device as its “in” file. This device cannot tell if it arrived."
            )
            button("Export saved reply again", .resend(approved))
            Text(
                "A verified key offer blocks further exports of this reply. Pact cannot recall earlier copies."
            )
            button("Check key offer and sign challenge", .update(.challenge(.sent)))
        case .received(let result):
            Group {
                switch result.decision {
                case .approved: Text("The paired device confirmed the test contact check")
                case .declined: Text("The paired device declined the test contact check")
                }
            }
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
            Label("Paired device", systemImage: "rectangle.portrait")
            Text(verbatim: result.deviceId.inValueOrder()).font(.body.monospaced())
            Label(
                "Both signatures matched the keys from this session.",
                systemImage: "checkmark.seal"
            )
            Label("The reply arrived within five minutes.", systemImage: "clock")
            if result.trustedDisplay {
                Label("Android trusted display proof verified.", systemImage: "checkmark.shield")
            } else {
                Label("No trusted display proof.", systemImage: "questionmark.circle")
            }
        }
    }

    @ViewBuilder
    private func waiting(expiry: UInt64, updated: Bool) -> some View {
        if updated {
            Text(
                "Put the reply exported before the update on this device as the “in” file. The original deadline still applies."
            )
        } else {
            Text(
                "Copy the “out” file to the other device as its “in” file. Put its reply on this device as the “in” file."
            )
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
        return ConfirmDecision(
            label: String(localized: "Rotate and sign key offer"),
            text:
                String(
                    localized:
                        "This replaces the “out” file. The previous X-Wing key can only receive messages for up to 24 hours. A restart, an uncertain clock or another rotation ends this period. The request deadline stays the same."
                )
        ) {
            model.run(.update(.rotate(expiry: expiry)), generation: current)
        }
    }

    private func button(_ label: LocalizedStringKey, _ action: Action) -> some View {
        let current = model.generation
        return Button(label) { model.run(action, generation: current) }
    }

    private func transfer(_ instruction: LocalizedStringKey) -> some View {
        Text(instruction)
    }

    @ViewBuilder
    private func comparison(_ code: String, match: Action) -> some View {
        Text("Compare every character on both screens in person. End the test if anything differs.")
        Fingerprint(code: code)
        button("The full code matches on both devices", match)
    }

    @ViewBuilder
    private func review(_ text: String, expiry: UInt64) -> some View {
        let current = model.generation
        Text(verbatim: text)
        Deadline(expiry: expiry)
        ContactApproval(text: text, expiry: expiry) {
            model.run(.reply(true), generation: current)
        }
        DecisionButton(label: String(localized: "Decline test contact check"), expiry: expiry) {
            model.run(.reply(false), generation: current)
        }
        .buttonStyle(.bordered)
        .tint(Color(uiColor: .label))
    }
}

struct ContactApproval: View {
    let text: String
    let expiry: UInt64
    let approve: () -> Void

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
        ConfirmDecision(
            label: String(localized: "Confirm test contact check"),
            text: text,
            expiry: expiry,
            approve: approve
        )
    }
}

struct ComparisonHeader: View {
    let phase: ComparisonPhase
    let progress: String?

    var body: some View {
        HStack(spacing: 16) {
            SplitDisc(stage: phase.disc).frame(width: 64, height: 64)
            Group {
                switch phase {
                case .first: Text("Comparison 1 of 2 · Public data")
                case .second: Text("Comparison 2 of 2 · Encrypted data")
                case .working: OperationProgress(progress: progress)
                case .transfer: Text("Exchange files by USB")
                case .missing, .paused: Text("Waiting for a file")
                case .unavailable: Text("The code is unavailable. End this test.")
                case .ready:
                    Text(
                        "Compare two codes in person, first for the offer and then for the introduction."
                    )
                }
            }.font(.headline).accessibilityAddTraits(.isHeader)
        }
    }
}

private struct OperationProgress: View {
    let progress: String?

    var body: some View {
        if let progress {
            ProgressView { Text(verbatim: progress) }
        } else {
            ProgressView("Waiting for the operation")
        }
    }
}

nonisolated enum ComparisonPhase {
    case ready, transfer, working, missing, paused, unavailable, first, second

    var disc: Int {
        switch self {
        case .first: 1
        case .second: 2
        default: 0
        }
    }
}

extension Step {
    nonisolated func comparisonPhase(busy: Bool, hasProblem: Bool) -> ComparisonPhase? {
        func comparison(_ phase: ComparisonPhase, _ code: String?) -> ComparisonPhase {
            if busy { return .working }
            guard let code, !code.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                return .unavailable
            }
            return hasProblem ? .paused : phase
        }
        switch self {
        case .idle:
            if hasProblem { return nil }
            return busy ? .working : .ready
        case .offer, .introduction, .quorum(_, .receive): break
        case .firstCode(let code): return comparison(.first, code)
        case .secondCode(let code): return comparison(.second, code)
        case .quorum(_, .compare(let round, let code)):
            return comparison(round == .card ? .first : .second, code)
        case .admission(let view):
            if view.actions.contains(.confirmPeer) { return comparison(.first, view.fingerprint) }
            if view.actions.contains(.confirmLink) { return comparison(.second, view.fingerprint) }
            guard view.actions.contains(.readCard) || view.actions.contains(.readSetup) else {
                return nil
            }
        default: return nil
        }
        if busy { return .working }
        return hasProblem ? .missing : .transfer
    }
}
