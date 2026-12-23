// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import SwiftUI

extension AdmissionRole {
    fileprivate nonisolated var name: String {
        switch self {
        case .broker: String(localized: "D1 · Existing device")
        case .device: String(localized: "D2 · New device")
        case .contact: String(localized: "Carol · Contact")
        }
    }
}

extension AdmissionAction {
    fileprivate nonisolated var label: String {
        switch self {
        case .readCard: String(localized: "Read peer’s public card")
        case .confirmPeer: String(localized: "I compared the full card code with my peer")
        case .readSetup: String(localized: "Read peer’s encrypted setup")
        case .confirmLink: String(localized: "I compared the full setup code with my peer")
        case .admit: String(localized: "Admit D2 for test contact checks")
        case .consent: String(localized: "Allow D1 to share my contact details with D2")
        case .receive: String(localized: "Verify incoming packet")
        case .retry: String(localized: "Reissue the saved reply to this input file")
        case .resend: String(localized: "Resend the saved test contact check")
        case .challenge: String(localized: "Send direct X-Wing challenge")
        case .verify: String(localized: "Sign a test contact check for Carol")
        case .decline: String(localized: "Sign a decline for D2")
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

extension AdmissionView {
    /// The instruction for this step, in the language of the app.
    var instruction: String {
        let base = stepText
        if let candidate { return String(localized: "\(base). D2 bundle \(candidate)") }
        guard let peer else { return base }
        let name =
            switch peer {
            case .broker: "D1"
            case .device: "D2"
            case .contact: String(localized: "contact")
            }
        return String(localized: "\(base) (\(name))")
    }

    private var stepText: String {
        switch step {
        case .card: String(localized: "Exchange public cards with the indicated peer")
        case .first: String(localized: "Compare the full public card fingerprint")
        case .setup: String(localized: "Exchange private link setup packets")
        case .second: String(localized: "Compare the full private link fingerprint")
        case .proof: String(localized: "Receive the new device's proofs of possession")
        case .admission: String(localized: "Admit this device for contact checks only")
        case .notice: String(localized: "Receive the signed device admission from the broker")
        case .askConsent:
            String(localized: "Allow the broker to share this contact with the admitted device")
        case .permission: String(localized: "Read the contact's signed consent")
        case .pins: String(localized: "Read the selected contact from the broker")
        case .submission: String(localized: "Read the new device's offer for this contact")
        case .introduction: String(localized: "Read the broker's addressed introduction")
        case .reply: String(localized: "Read the contact's direct reply")
        case .direct: String(localized: "Exchange direct X-Wing challenges and acknowledgments")
        case .active: String(localized: "Direct route confirmed for a test contact check")
        case .review:
            String(
                localized:
                    "D2 asks you to confirm receipt of this test contact check. No payment is authorized."
            )
        case .waiting: String(localized: "Read the signed reply on the new route")
        case .done:
            switch role {
            case .broker: String(localized: "Trial completed")
            case .contact: String(localized: "You signed a confirmation for D2.")
            case .device:
                String(
                    localized: "Carol confirmed the test contact check. Both signatures verified."
                )
            }
        case .declined:
            role == .contact
                ? String(localized: "You signed a decline for D2.")
                : String(
                    localized: "Carol declined the test contact check. Both signatures verified."
                )
        }
    }
}

struct AdmissionControls: View {
    let model: StageModel
    let snapshot: AdmissionView

    var body: some View {
        let current = model.generation
        LabeledContent("This device", value: snapshot.role.name)
        Text(verbatim: snapshot.instruction)
        if let fingerprint = snapshot.fingerprint {
            Text(
                "Compare every character on both screens in person. Cancel the admission if anything differs."
            )
            Fingerprint(code: fingerprint)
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
                "After a resume, export the saved packet. Copy the “out” file to the intended peer as its “in” file. A local export gives no receipt."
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
                    ContactApproval(text: snapshot.instruction, expiry: expiry) {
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
                    ? String(
                        localized:
                            "D1 will introduce your device and its verified keys to D2. D2 and this device must then confirm their own keys directly."
                    )
                    : String(
                        localized:
                            "D2 can exchange test contact checks with the selected contact after direct key confirmation. D2 receives no management authority."
                    )
                ConfirmDecision(label: action.label, text: "\(snapshot.instruction)\n\n\(terms)") {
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
