// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CoreBluetooth
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    extension EnvironmentValues {
        @Entry var nearbyScanner: PairingScanner?
    }

    struct NearbyTransfer: View {
        let scanner: PairingScanner
        var send: (() async -> Data?)?
        var receive: (Data) -> Void = { _ in }

        @State private var radio = NearbyConnection()
        @State private var scanning = false
        @State private var denied = false
        @State private var failed = false
        @State private var busy = false
        @State private var retired = false
        @Environment(\.scenePhase) private var phase
        @Environment(\.dismiss) private var dismiss

        var body: some View {
            NavigationStack {
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        if failed || radio.state == .failed {
                            Text(requestsText("Transfer stopped. Check Bluetooth and try again."))
                            Text(
                                requestsText(
                                    "Keep both phones unlocked and Pact in front. Check Bluetooth access, then start again with a new code."
                                )
                            )
                            if [.denied, .restricted].contains(CBManager.authorization) {
                                Text(
                                    requestsText(
                                        "Allow Bluetooth access in Settings to transfer the file."
                                    )
                                )
                                SettingsButton()
                            }
                            Button(requestsText("Start again")) { restart() }
                                .buttonStyle(.borderedProminent).disabled(busy)
                        } else if scanning {
                            camera
                        } else {
                            progress
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
                }
                .readingPane()
                .navigationTitle(Text(requestsText("Nearby transfer")))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(requestsText("Close")) { stop() }
                    }
                }
            }
            .privacyCover()
            .onChange(of: phase) { _, state in
                if state == .background { stop() }
            }
            .onDisappear {
                retired = true
                failed = true
                radio.stop()
            }
        }

        @ViewBuilder private var camera: some View {
            Text(requestsText("Scan the Bluetooth code on the other phone."))
            if denied {
                CameraSettings()
            }
            scanner.make(
                PairingScanRequest(
                    message: .offer,
                    onText: scan,
                    onCameraDenied: { denied = $0 }
                )
            )
            .scannerHeight()
            .frame(height: denied ? 0 : nil)
            .clipped()
        }

        @ViewBuilder private var progress: some View {
            switch radio.state {
            case .idle:
                Text(
                    requestsText(
                        "Keep both apps open. For Android, scan its code. For two iPhones, show the code on one and scan it on the other."
                    )
                )
                Button(requestsText("Scan Bluetooth code")) { scanning = true }
                    .buttonStyle(.borderedProminent).disabled(busy)
                Button(requestsText("Show Bluetooth code")) { begin(nil) }
                    .buttonStyle(.bordered).disabled(busy)
            case .showing:
                Text(requestsText("Only let the other phone scan this code."))
                if let stream = radio.stream { PairingQrImage(part: stream.code) }
            case .waiting, .transferring:
                ProgressView(requestsText("Connecting and transferring…"))
            case .received:
                Text(requestsText("File received. Close this screen to verify it."))
            case .sent:
                Text(requestsText("Transfer finished. Check the result on the other phone."))
            case .failed:
                EmptyView()
            }
        }

        private func scan(_ code: String) {
            guard scanning, !busy, !retired, phase == .active else { return }
            scanning = false
            do {
                begin(try NearbyStream.scan(code, sending: send != nil))
            } catch { failed = true }
        }

        private func begin(_ scanned: String?) {
            guard !busy, !retired, phase == .active else { return }
            busy = true
            Task {
                defer { busy = false }
                let file = await send?()
                guard !retired, phase == .active else { return }
                do {
                    if send != nil && file == nil { throw NearbyStream.Failure.invalid }
                    let key = try scanned ?? TrialRadio.key()
                    let stream = try NearbyStream(key: key, file: file)
                    if let send, let file {
                        radio.validate = { await send() == file }
                    }
                    radio.start(stream, central: scanned != nil, receive: receive)
                } catch { failed = true }
            }
        }

        /// A stopped connection keeps nothing, so a new attempt needs a new one.
        private func restart() {
            guard !busy, phase == .active else { return }
            retired = false
            radio.stop()
            radio = NearbyConnection()
            failed = false
            scanning = false
        }

        private func stop() {
            retired = true
            radio.stop()
            dismiss()
        }
    }
#endif
