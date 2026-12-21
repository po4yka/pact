// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import AVFoundation
    import PactRequests
    import SwiftUI
    import UIKit
    import Vision
    import VisionKit

    /// The camera of the pairing scan on a device: VisionKit
    /// `DataScannerViewController`, QR codes only, on-device, with the system
    /// highlight and no own overlay, blur or dim (docs/DESIGN.md §5.4). Each
    /// return to the foreground checks the camera access again, so that the
    /// scan step shows the camera after the user allowed it in Settings.
    struct PairingCamera: View {
        let request: PairingScanRequest

        @Environment(\.scenePhase) private var scenePhase
        private enum StateOfCamera { case waiting, ready, unavailable }
        @State private var camera = StateOfCamera.waiting

        static let scanner = PairingScanner { PairingCamera(request: $0) }

        var body: some View {
            Group {
                switch camera {
                case .waiting:
                    ProgressView()
                case .ready:
                    DataScannerView(onText: request.onText, failed: unavailable)
                        .ignoresSafeArea(edges: .horizontal)
                        .accessibilityHidden(true)
                case .unavailable:
                    ScrollView {
                        VStack(alignment: .leading, spacing: 16) {
                            Text("Code scanner unavailable")
                                .font(.title2.bold())
                                .accessibilityAddTraits(.isHeader)
                                .accessibilityIdentifier("pairing.camera.unavailable")
                            if DataScannerViewController.isSupported {
                                Button("Try again") { Task { await check() } }
                                    .buttonStyle(.borderedProminent)
                            } else {
                                Text("This device does not support scanning codes.")
                                    .fixedSize(horizontal: false, vertical: true)
                                    .accessibilityIdentifier("pairing.camera.unsupported")
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 36)
                        .padding(.vertical)
                    }
                }
            }
            .task(id: scenePhase) {
                if scenePhase == .active { await check() }
            }
        }

        private func unavailable() {
            camera = .unavailable
            request.onScannerUnavailable?(true)
        }

        private func check() async {
            guard DataScannerViewController.isSupported else {
                unavailable()
                return
            }
            let status = AVCaptureDevice.authorizationStatus(for: .video)
            let granted =
                switch status {
                case .authorized: true
                case .notDetermined: await AVCaptureDevice.requestAccess(for: .video)
                default: false
                }
            guard !Task.isCancelled else { return }
            request.onCameraDenied(!granted)
            guard !granted || DataScannerViewController.isAvailable else {
                unavailable()
                return
            }
            camera = granted ? .ready : .waiting
            request.onScannerUnavailable?(false)
        }
    }

    /// The system scanner. It reports each QR text that it reads: an
    /// animated code changes the text of the same item, so an update counts
    /// as a new text.
    private struct DataScannerView: UIViewControllerRepresentable {
        let onText: (String) -> Void

        let failed: () -> Void

        func makeCoordinator() -> Coordinator {
            Coordinator(onText: onText, failed: failed)
        }

        func makeUIViewController(context: Context) -> DataScannerViewController {
            let scanner = DataScannerViewController(
                recognizedDataTypes: [.barcode(symbologies: [.qr])],
                qualityLevel: .balanced,
                recognizesMultipleItems: false,
                isHighFrameRateTrackingEnabled: true,
                isPinchToZoomEnabled: false,
                isGuidanceEnabled: false,
                isHighlightingEnabled: true
            )
            scanner.delegate = context.coordinator
            return scanner
        }

        func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
            context.coordinator.onText = onText
            guard !scanner.isScanning else { return }
            do {
                try scanner.startScanning()
            } catch {
                context.coordinator.reportFailure()
            }
        }

        static func dismantleUIViewController(
            _ scanner: DataScannerViewController,
            coordinator: Coordinator
        ) {
            coordinator.failed = nil
            scanner.delegate = nil
            scanner.stopScanning()
        }

        final class Coordinator: NSObject, DataScannerViewControllerDelegate {
            var onText: (String) -> Void

            var failed: (() -> Void)?

            init(onText: @escaping (String) -> Void, failed: @escaping () -> Void) {
                self.onText = onText
                self.failed = failed
            }

            func reportFailure() {
                Task { @MainActor [weak self] in self?.failed?() }
            }

            func dataScanner(
                _ dataScanner: DataScannerViewController,
                becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable
            ) {
                reportFailure()
            }

            func dataScanner(
                _ dataScanner: DataScannerViewController,
                didAdd addedItems: [RecognizedItem],
                allItems: [RecognizedItem]
            ) {
                report(addedItems)
            }

            func dataScanner(
                _ dataScanner: DataScannerViewController,
                didUpdate updatedItems: [RecognizedItem],
                allItems: [RecognizedItem]
            ) {
                report(updatedItems)
            }

            private func report(_ items: [RecognizedItem]) {
                for case .barcode(let code) in items {
                    if let text = code.payloadStringValue { onText(text) }
                }
            }
        }
    }
#endif
