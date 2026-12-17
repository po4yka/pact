// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactRequests
    import PactVault
    import SwiftUI

    /// The requests area of a debug build with the trial path (ADR-038).
    /// Without a device passcode it shows the vault texts and opens no
    /// session. While a screen capture runs, it shows the practice.
    struct TrialRequestsArea: View {
        let trial: TrialSessionHolder

        var body: some View {
            switch trial.content {
            case .passcodeRequired:
                NavigationStack {
                    PasscodeRequiredView()
                        .navigationTitle(Text("Requests"))
                        .navigationBarTitleDisplayMode(.inline)
                }
            case .practice:
                RequestPractice()
            case .inbox(let model):
                RequestsHost(model: model, onEndSession: { trial.end() })
                    .id(ObjectIdentifier(model))
            }
        }
    }
#endif
