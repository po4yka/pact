// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    struct CameraSettings: View {
        var body: some View {
            Text(requestsText("Allow camera access in Settings to scan the code."))
            SettingsButton()
        }
    }

    struct SettingsButton: View {
        @Environment(\.openURL) private var open

        var body: some View {
            Button(requestsText("Open settings")) {
                if let url = URL(string: UIApplication.openSettingsURLString) { open(url) }
            }
            .accessibilityIdentifier("qr.settings")
        }
    }

    extension View {
        /// The camera and the text around it must both fit in a landscape window.
        func scannerHeight() -> some View {
            containerRelativeFrame(.vertical) { height, _ in min(330, max(180, height * 0.7)) }
        }
    }

    struct QrSend: View {
        let model: InboxModel
        let kind: SendKind
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @State private var frame: String?
        @State private var failed = false

        var body: some View {
            NavigationStack {
                ScrollView {
                    VStack(spacing: 16) {
                        if failed {
                            Text(requestsText("Transfer stopped. Close this screen and try again."))
                        } else {
                            Text(
                                requestsText(
                                    "Keep the other camera on this code until the scan finishes."
                                )
                            )
                            if let frame {
                                PairingQrImage(part: frame).changingCodeHint()
                            } else {
                                ProgressView()
                            }
                        }
                    }.padding()
                }
                .navigationTitle(
                    Text(kind == .request ? requestsText("Request QR") : requestsText("Reply QR"))
                )
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { dismiss() }
                    }
                }
            }
            .privacyCover()
            .task(id: phase) {
                frame = nil
                if phase == .background { dismiss() }
                if phase == .active { await animate() }
            }
        }

        private func animate() async {
            guard let packet = await model.delivery(kind), !Task.isCancelled else {
                if !Task.isCancelled { failed = true }
                return
            }
            do {
                let parts = try TrialQr.parts(kind == .request ? .capsule : .reply, bytes: packet)
                while !Task.isCancelled {
                    frame = try parts.next()
                    try await Task.sleep(for: PairingModel.partInterval)
                    guard await model.stillDelivers(kind, packet), !Task.isCancelled else {
                        frame = nil
                        failed = true
                        return
                    }
                }
            } catch {
                if !Task.isCancelled { failed = true }
            }
        }
    }

    struct QrScan: View {
        let scanner: PairingScanner
        let kind: TrialQrKind
        let instruction: LocalizedStringResource
        let receive: (Data) -> Bool
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @State private var denied = false
        @State private var reader: (any TrialQrReader)?
        @State private var progress: TrialQrProgress?
        @State private var failed = false
        @State private var complete = false

        var body: some View {
            NavigationStack {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        Text(instruction)
                        scanner.make(
                            PairingScanRequest(
                                message: .offer,
                                onText: read,
                                onCameraDenied: { denied = $0 }
                            )
                        )
                        .scannerHeight()
                        .frame(height: denied ? 0 : nil)
                        .clipped()
                        if denied {
                            CameraSettings()
                        }
                        ScanProgress(
                            accepted: Set(0..<(progress?.read ?? 0)),
                            total: progress?.total
                        )
                        if failed {
                            Text(
                                requestsText(
                                    "Check the code type. Use all parts from the same set."
                                )
                            )
                        }
                        if !denied {
                            Button(requestsText("Restart scan")) { reset() }.buttonStyle(.bordered)
                        }
                    }.padding()
                }
                .navigationTitle(Text(requestsText("Scan QR codes")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { stop() }
                    }
                }
            }
            .privacyCover()
            .onAppear { reset() }
            .onDisappear { reader = nil }
            .onChange(of: phase) { _, value in if value == .background { stop() } }
        }

        private func stop() {
            reader = nil
            dismiss()
        }

        private func reset() {
            reader = try? TrialQr.reader(kind)
            progress = nil
            failed = reader == nil
        }

        private func read(_ text: String) {
            guard let reader, !complete, phase == .active else { return }
            do {
                guard let state = try reader.receive(text) else {
                    progress = try reader.progress()
                    failed = true
                    return
                }
                progress = state
                failed = false
                if state.complete, let message = try reader.message() {
                    if receive(message) {
                        complete = true
                        stop()
                    } else {
                        reset()
                        failed = true
                    }
                }
            } catch {
                reset()
                failed = true
            }
        }
    }
#endif
