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
        @State private var allowed = false

        /// The slot of the pairing flow.
        static let scanner = PairingScanner { PairingCamera(request: $0) }

        var body: some View {
            Group {
                if allowed, DataScannerViewController.isSupported {
                    DataScannerView(onText: request.onText)
                        .ignoresSafeArea(edges: .horizontal)
                } else {
                    Color.black
                }
            }
            .accessibilityHidden(true)
            .task { await check() }
            .onChange(of: scenePhase) { _, phase in
                guard phase == .active else { return }
                Task { await check() }
            }
        }

        private func check() async {
            let status = AVCaptureDevice.authorizationStatus(for: .video)
            let granted =
                switch status {
                case .authorized: true
                case .notDetermined: await AVCaptureDevice.requestAccess(for: .video)
                default: false
                }
            allowed = granted
            request.onCameraDenied(!granted)
        }
    }

    /// The system scanner. It reports each QR text that it reads: an
    /// animated code changes the text of the same item, so an update counts
    /// as a new text.
    private struct DataScannerView: UIViewControllerRepresentable {
        let onText: (String) -> Void

        func makeCoordinator() -> Coordinator {
            Coordinator(onText: onText)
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
            guard !scanner.isScanning, DataScannerViewController.isAvailable else { return }
            try? scanner.startScanning()
        }

        static func dismantleUIViewController(
            _ scanner: DataScannerViewController,
            coordinator: Coordinator
        ) {
            scanner.stopScanning()
        }

        final class Coordinator: NSObject, DataScannerViewControllerDelegate {
            var onText: (String) -> Void

            init(onText: @escaping (String) -> Void) {
                self.onText = onText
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
