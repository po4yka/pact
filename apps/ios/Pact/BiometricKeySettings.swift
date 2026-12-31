// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import LocalAuthentication
    import PactPlatform
    import SwiftUI

    /// The setting of the optional biometric approval key of ADR-054. It is off by default. The
    /// switch makes the key, and turning it off deletes it. A phone without a usable Face ID or
    /// Touch ID says why the key is not offered.
    struct BiometricKeySettings: View {
        private let key = BiometricApprovalKey()
        @State private var state: BiometricKeyState = .absent
        /// Pact cannot read the key now, for example without the permission for Face ID. The
        /// switch stays, so that the user can turn the key off.
        @State private var unreadable = false
        @State private var offered = false
        @State private var failed = false
        @State private var turningOff = false

        var body: some View {
            List {
                Section {
                    Text(
                        "With this key, an approval tells your contact that you confirmed it with your face or fingerprint. The passcode does not open this key."
                    )
                    if offered || isOn {
                        Toggle("Biometric key", isOn: on)
                            .accessibilityIdentifier("biometricKey.toggle")
                    }
                    if unreadable && offered {
                        Text(
                            "Pact cannot read the biometric key now and does not know why. Try again later."
                        )
                        .accessibilityIdentifier("biometricKey.unreadable")
                    } else if unreadable || (!offered && state != .ready) {
                        Text(
                            "Pact cannot use Face ID or Touch ID on this phone, so it cannot offer this key."
                        )
                        .accessibilityIdentifier("biometricKey.absent")
                    }
                    if let status {
                        Text(status)
                            .accessibilityIdentifier("biometricKey.status")
                    }
                    if state == .ended, offered {
                        Button("Make a new biometric key", action: make)
                    }
                    if failed {
                        Text("Pact could not change the key. Try again.")
                    }
                } footer: {
                    Text(
                        "After you turn the key on or make a new one, meet each contact who is to see it and change the relationship. On the pairing screen, select “A contact with the same phone”."
                    )
                }
            }
            .navigationTitle("Biometric key")
            .onAppear(perform: refresh)
            .alert("Turn off the biometric key?", isPresented: $turningOff) {
                Button("Turn off the key", role: .destructive, action: remove)
                Button("Cancel", role: .cancel) {}
            } message: {
                Text(
                    "Pact deletes the key. A contact who expects it will see that your new approvals do not use it. A saved contact can get a new key only when you meet."
                )
            }
        }

        private var status: LocalizedStringResource? {
            switch state {
            case .unconfirmed:
                "The key is on. Pact checks it with Face ID or Touch ID before the next pairing."
            case .ended:
                "Your biometric key stopped, because the biometrics on this phone changed. Make a new one in Settings, or turn it off."
            case .ready, .absent: nil
            }
        }

        private var isOn: Bool { unreadable || state != .absent }

        private var on: Binding<Bool> {
            Binding(get: { isOn }, set: { wanted in wanted ? make() : (turningOff = true) })
        }

        private func refresh() {
            let read = try? key.state()
            unreadable = read == nil
            state = read ?? .absent
            var error: NSError?
            let context = LAContext()
            offered =
                unsafe context.canEvaluatePolicy(
                    .deviceOwnerAuthenticationWithBiometrics,
                    error: &error
                ) || error?.code == LAError.biometryLockout.rawValue
        }

        private func make() {
            change { [key] in _ = try key.create() }
        }

        private func remove() {
            change { [key] in try key.delete() }
        }

        /// The Secure Enclave needs time for the two keys, so the change runs off the main actor.
        private func change(_ work: @escaping @Sendable () throws -> Void) {
            Task {
                failed = !(await Task.detached { (try? work()) != nil }.value)
                refresh()
            }
        }
    }
#endif
