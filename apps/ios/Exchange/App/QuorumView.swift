// SPDX-License-Identifier: MPL-2.0

import Foundation
import SwiftUI

struct QuorumSetup: View {
    let model: StageModel
    @State private var trial = QuorumTrial()

    var body: some View {
        let current = model.generation
        Text(
            "Use four devices. Give each a different role. Choose the same scope and circle on all four."
        )
        Picker("This device", selection: $trial.role) {
            ForEach(Role.allCases, id: \.self) { role in Text(role.name) }
        }
        Picker("Scope", selection: $trial.scope) {
            ForEach(Scope.allCases, id: \.self) { scope in Text(scope.name) }
        }
        Toggle("Relay has a common circle", isOn: $trial.commonCircle)
        Text("A common circle means Relay has the test identity and Reader in the same circle.")
        Text(trial.terms)
        Button("Start quorum test") {
            model.run(.startQuorum(trial), generation: current)
        }
    }
}

extension QuorumTrial {
    fileprivate var terms: String {
        switch scope {
        case .identity:
            String(
                localized:
                    "One test policy change. Collector and Voter belong to the same test identity. Version 2 removes test approval permission from Voter for the whole identity."
            )
        case .relationship:
            String(
                localized:
                    "One test policy change. Collector and Voter belong to the same test identity. Version 2 removes test approval permission from Voter only for the relationship with Relay."
            )
        }
    }
}

struct QuorumView: View {
    let model: StageModel
    let trial: QuorumTrial
    let step: QuorumStep

    var body: some View {
        LabeledContent("This device", value: trial.role.name)
        LabeledContent("Scope", value: trial.scope.name)
        LabeledContent(
            "Common circle at Relay",
            value: trial.commonCircle ? String(localized: "Yes") : String(localized: "No")
        )
        Text(trial.terms)
        content
    }

    @ViewBuilder
    private var content: some View {
        switch step {
        case .receive(let round, let count):
            Text(round.copyToPeers)
            Text("Read \(count) of 3 peer files")
            button(round.readNext, .receive(round, count))
        case .compare(let round, let code):
            Text(round.compareCodes)
            Fingerprint(code: code)
            button("All four codes and settings match", .match(round))
        case .review(let text):
            Text(verbatim: text)
            review(text)
        case .voted:
            Text("One vote cannot change the policy.")
            if trial.role == .collector {
                Text("Put Voter’s encrypted vote on this device as the “in” file.")
                button("Verify vote and apply event", .collect)
            } else {
                Text(
                    "Copy the “out” file to Collector. Wait for the complete event. Put it on this device as the “in” file."
                )
                button("Verify and apply event", .apply)
            }
        case .conflict:
            Text("Conflicting events. Further operations are blocked. End the test on all devices.")
        case .applied:
            Text("Verified both votes and applied version 2 here.")
            afterEvent
        case .duplicate:
            Text("Duplicate event. The local policy did not change again.")
            afterEvent
        case .exported(let destination):
            Text(destination.copyOutNotice)
            afterEvent
        }
    }

    @ViewBuilder
    private func review(_ details: String) -> some View {
        switch trial.role {
        case .collector, .voter:
            let current = model.generation
            Text("Check the device and scope. Both votes are needed. End the test if you disagree.")
            Text("Recipients can keep and show the signed votes. Pact cannot recall a copy.")
            ConfirmDecision(
                label: String(localized: "Vote to remove test permission"),
                text: "\(trial.terms)\n\n\(details)"
            ) {
                model.run(.quorum(trial, .vote), generation: current)
            }
        case .relay:
            Text("Put Collector’s complete event on this device as the “in” file.")
            button("Verify and apply event", .apply)
        case .reader:
            if !trial.commonCircle || trial.scope == .relationship { noForwarding }
            if trial.scope == .identity {
                Text("If a forwarded event arrives, put it on this device as the “in” file.")
                button("Verify and apply event", .apply)
            }
        }
    }

    @ViewBuilder
    private var afterEvent: some View {
        switch trial.role {
        case .collector:
            Text("Export separately for each recipient. The next export replaces the “out” file.")
            button("Export for Voter", .send(.voter))
            button("Export for Relay", .send(.relay))
        case .relay:
            if trial.scope == .identity && trial.commonCircle {
                button("Forward to Reader", .send(.reader))
            } else {
                noForwarding
            }
        case .reader, .voter:
            EmptyView()
        }
        if trial.role != .collector {
            button("Verify another copy", .apply)
        }
    }

    private var noForwarding: some View {
        Text(
            "Forwarding to Reader is blocked. It requires identity scope and a common circle at Relay."
        )
    }

    private func button(_ label: LocalizedStringKey, _ action: QuorumAction) -> some View {
        let current = model.generation
        return Button(label) { model.run(.quorum(trial, action), generation: current) }
    }
}
