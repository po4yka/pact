// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import SwiftUI

extension AdmissionRole {
    fileprivate nonisolated var name: String {
        switch self {
        case .broker: "D1 · Existing device"
        case .device: "D2 · New device"
        case .contact: "Carol · Contact"
        }
    }
}

extension AdmissionAction {
    fileprivate nonisolated var label: String {
        switch self {
        case .readCard: "Read peer’s public card"
        case .confirmPeer: "I compared the full card code with my peer"
        case .readSetup: "Read peer’s encrypted setup"
        case .confirmLink: "I compared the full setup code with my peer"
        case .admit: "Admit D2 for test contact checks"
        case .consent: "Allow D1 to share my contact details with D2"
        case .receive: "Verify incoming packet"
        case .retry: "Reissue the saved reply to this input file"
        case .resend: "Resend the saved test contact check"
        case .challenge: "Send direct X-Wing challenge"
        case .verify: "Sign a test contact check for Carol"
        case .decline: "Sign a decline for D2"
        }
    }
}

struct AdmissionSetup: View {
    let model: StageModel
    @State private var role = AdmissionRole.broker

    var body: some View {
        let current = model.generation
        Text(
            "D1 sets up separate links with Carol and D2. D2 can use the admitted link for a test contact check. It receives no management permission."
        )
        Picker("This device", selection: $role) {
            ForEach([AdmissionRole.broker, .device, .contact], id: \.self) { role in
                Text(role.name).tag(role)
            }
        }
        Button("Start admission as \(role.name)") {
            model.run(.admissionStart(role), generation: current)
        }
        Text(
            "To continue after a restart, unlock this device on the same boot within the original five minutes."
        )
        Button("Resume from vault") { model.run(.admissionResume, generation: current) }
        CancelAdmission(model: model)
    }
}

struct AdmissionControls: View {
    let model: StageModel
    let snapshot: AdmissionView

    var body: some View {
        let current = model.generation
        LabeledContent("This device", value: snapshot.role.name)
        Text(verbatim: snapshot.step)
        if let fingerprint = snapshot.fingerprint {
            Text(
                "Compare every character on both screens in person. Cancel the admission if anything differs."
            )
            Text(verbatim: fingerprint).font(.body.monospaced())
        }
        if let expiry = snapshot.deadlineSeconds {
            Deadline(expiry: expiry)
        }
        if let checks = snapshot.decisionVaultChecks {
            Text(
                "Vault checks for this decision: \(Int(checks)). Pact checks the command, prepares the file and checks the export. You also authorize both signing keys."
            )
        }
        actions
        if snapshot.hasPacket {
            Text(
                "After a resume, export the saved packet. Copy out to the intended peer’s in. A local export gives no receipt."
            )
            Button("Export saved packet again") {
                model.run(.admissionExport(snapshot), generation: current)
            }
        }
        CancelAdmission(model: model)
    }

    private var actions: some View {
        let current = model.generation
        return ForEach(snapshot.actions, id: \.self) { action in
            if action == .verify && snapshot.role == .contact {
                if let expiry = snapshot.deadlineSeconds {
                    ContactApproval(text: snapshot.step, expiry: expiry) {
                        model.run(.admissionSubmit(action), generation: current)
                    }
                }
            } else if action == .decline {
                if let expiry = snapshot.deadlineSeconds {
                    DecisionButton(label: action.label, expiry: expiry) {
                        model.run(.admissionSubmit(action), generation: current)
                    }
                }
            } else if action == .consent || action == .admit {
                let terms =
                    action == .consent
                    ? "D1 will introduce your device and its verified keys to D2. D2 and this device must then confirm their own keys directly."
                    : "D2 can exchange test contact checks with the selected contact after direct key confirmation. D2 receives no management authority."
                ConfirmDecision(label: action.label, text: "\(snapshot.step)\n\n\(terms)") {
                    model.run(.admissionSubmit(action), generation: current)
                }
            } else {
                Button(action.label) {
                    model.run(.admissionSubmit(action), generation: current)
                }
            }
        }
    }
}

private struct CancelAdmission: View {
    let model: StageModel
    @State private var confirm = false

    var body: some View {
        let current = model.generation
        Button("Cancel admission on this device", role: .destructive) { confirm = true }
            .alert("Discard this device’s saved admission?", isPresented: $confirm) {
                Button("Keep admission", role: .cancel) {}
                Button("Discard admission", role: .destructive) {
                    model.run(.admissionCancel, generation: current)
                }
            } message: {
                Text(
                    "This ends local recovery and repeat exports. Packets already copied to other devices remain there."
                )
            }
    }
}
