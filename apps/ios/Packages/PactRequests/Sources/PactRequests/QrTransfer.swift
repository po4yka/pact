// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Observation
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
                .readingPane()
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

    /// Retain partial QR data only for this presentation. A display change
    /// can rebuild the scanner without starting a new transfer.
    @Observable
    final class ScanSession: Identifiable {
        let kind: TrialQrKind
        private var reader: (any TrialQrReader)?
        private(set) var progress: TrialQrProgress?
        private(set) var failed = false
        private var retired = false

        init(_ kind: TrialQrKind) {
            self.kind = kind
            reset()
        }

        func stop() {
            retired = true
            reader = nil
            progress = nil
        }

        func reset() {
            guard !retired else { return }
            reader = try? TrialQr.reader(kind)
            progress = nil
            failed = reader == nil
        }

        func read(_ text: String, receive: (Data) -> Bool) -> Bool {
            guard let reader, !retired else { return false }
            do {
                guard let state = try reader.receive(text) else {
                    progress = try reader.progress()
                    failed = true
                    return false
                }
                progress = state
                failed = false
                if state.complete, let message = try reader.message() {
                    if receive(message) {
                        stop()
                        return true
                    }
                    reset()
                    failed = true
                }
            } catch {
                reset()
                failed = true
            }
            return false
        }
    }

    struct QrScan: View {
        let scanner: PairingScanner
        let session: ScanSession
        let instruction: LocalizedStringResource
        let receive: (Data) -> Bool
        @Environment(\.dismiss) private var dismiss
        @Environment(\.scenePhase) private var phase
        @State private var denied = false

        var body: some View {
            NavigationStack {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        Text(instruction)
                        camera
                        ScanProgress(
                            accepted: Set(0..<(session.progress?.read ?? 0)),
                            total: session.progress?.total
                        )
                        if session.failed {
                            Text(
                                requestsText(
                                    "Check the code type. Use all parts from the same set."
                                )
                            )
                        }
                        if !denied {
                            Button(requestsText("Restart scan")) { session.reset() }.buttonStyle(
                                .bordered
                            )
                        }
                    }.padding()
                }
                .readingPane()
                .navigationTitle(Text(requestsText("Scan QR codes")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { stop() }
                    }
                }
            }
            .privacyCover()
            .onChange(of: phase) { _, value in if value == .background { stop() } }
        }

        @ViewBuilder private var camera: some View {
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
        }

        private func stop() {
            session.stop()
            dismiss()
        }

        private func read(_ text: String) {
            guard phase == .active else { return }
            if session.read(text, receive: receive) { dismiss() }
        }
    }
#endif
