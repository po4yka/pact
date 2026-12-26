// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactRequests
    import PactVault
    import SwiftUI
    import UIKit

    /// The requests area of a debug build with the trial path (ADR-038).
    /// Without a device passcode it shows the vault texts and opens no
    /// session. While a screen capture runs, it shows the practice.
    struct TrialRequestsArea: View {
        let trial: TrialSessionHolder
        var showRequests: (() -> Void)?

        @Environment(\.openURL) private var openURL

        var body: some View {
            switch trial.content {
            case .passcodeRequired:
                NavigationStack {
                    PasscodeRequiredView()
                        .navigationTitle(showRequests == nil ? Text("Requests") : Text("Contacts"))
                        .navigationBarTitleDisplayMode(.inline)
                }
            case .practice:
                if showRequests == nil { RequestPractice() } else { ContactPractice(finish: nil) }
            case .inbox(let model):
                Group {
                    if let saved = trial.session?.saved {
                        SavedRequestsHost(
                            model: saved,
                            scanner: trial.scanner,
                            openSettings: {
                                if let url = URL(string: UIApplication.openSettingsURLString) {
                                    openURL(url)
                                }
                            },
                            showRequests: showRequests
                        )
                    } else {
                        RequestsHost(
                            model: model,
                            onEndSession: { trial.end() },
                            scanner: trial.scanner,
                            onOpenSettings: {
                                if let url = URL(string: UIApplication.openSettingsURLString) {
                                    openURL(url)
                                }
                            }
                        )
                        .id(ObjectIdentifier(model))
                    }
                }
                .task { await TrialCallerAdvice.requestPermission() }
            }
        }
    }
#endif
