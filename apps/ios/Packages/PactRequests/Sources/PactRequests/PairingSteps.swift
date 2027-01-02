// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// The scan step: the camera fills the top of the screen, and the texts
/// and the progress are below it, not over it. The order of the texts is
/// the same as on Android: the title, the scan text, the keep text, then
/// the progress. "Show my code" in the navigation bar goes back to the
/// code of this phone.
struct PairingScanStep: View {
    let model: PairingModel
    let code: Int
    let scanner: PairingScanner
    let onOpenSettings: () -> Void
    let titleFocused: AccessibilityFocusState<Bool>.Binding

    @State private var scannerUnavailable = false

    var body: some View {
        if model.cameraDenied {
            PairingPage {
                PairingCard {
                    title
                    scanText
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Text(
                        requestsText(
                            "Pact needs the camera to scan the code. Allow camera access in Settings."
                        )
                    )
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityIdentifier("pairing.camera.denied")
                }
                PairingButton(
                    title: requestsText("Open settings"),
                    prominent: true,
                    identifier: "pairing.camera.settings",
                    action: onOpenSettings
                )
            }
            .background {
                scanner.make(request)
                    .frame(width: 0, height: 0)
                    .hidden()
            }
        } else {
            GeometryReader { proxy in
                let panels = PairingPanels(proxy)
                let layout = panels?.layout ?? AnyLayout(VStackLayout(spacing: 0))
                layout {
                    scanner.make(request)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .frame(width: panels?.firstWidth, height: panels?.firstHeight)
                        .accessibilityIdentifier("pairing.camera")
                    if !scannerUnavailable {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 12) {
                                title
                                scanText
                                Text(requestsText("Keep the camera on the code."))
                                ScanProgress(
                                    accepted: Set(0..<(model.progress?.read ?? 0)),
                                    total: model.progress?.total
                                )
                                .accessibilityIdentifier("pairing.progress")
                            }
                            .font(.body)
                            .foregroundStyle(Color(uiColor: .label))
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding()
                        }
                        .frame(maxHeight: panels == nil ? min(280, proxy.size.height / 2) : nil)
                        .fixedSize(horizontal: false, vertical: panels == nil)
                        .frame(width: panels?.secondWidth, height: panels?.secondHeight)
                        .background(Color(uiColor: .systemBackground))
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        }
    }

    /// The camera stays in the view also after a denial, hidden, so that it
    /// can see when the user allows the camera in Settings.
    private var request: PairingScanRequest {
        PairingScanRequest(
            message: PairingMessage(code: code),
            onText: { text in Task { await model.scanned(text) } },
            onCameraDenied: { model.setCameraDenied($0) },
            onScannerUnavailable: { scannerUnavailable = $0 }
        )
    }

    /// The same text on the scan step and on the camera-denied step, as on
    /// Android.
    private var scanText: some View {
        Text(
            requestsText(
                "Scan the code directly from the screen of the other phone, not from a photo or a forwarded image. If both phones show the camera, tap “Show my code” on one of them."
            )
        )
        .accessibilityIdentifier("pairing.text")
    }

    private var title: some View {
        Text(requestsText("Scan the code on the other phone"))
            .font(.title2.bold())
            .accessibilityAddTraits(.isHeader)
            .accessibilityFocused(titleFocused)
            .accessibilityIdentifier("pairing.title")
    }
}
