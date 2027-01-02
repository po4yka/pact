// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import SwiftUI
    import UIKit

    enum EmergencyPaper {
        private static let page = CGRect(x: 0, y: 0, width: 595, height: 842)

        static func make(_ bytes: Data) async throws -> Data {
            let verified = try EmergencyRecord(bytes)
            let parts = try TrialQr.parts(.emergency, bytes: bytes)
            var codes: [UIImage] = []
            for _ in 0..<parts.total {
                try Task.checkCancellation()
                guard let image = await QrMatrix.render(try parts.next())?.image(moduleScale: 5)
                else { throw TrialFailure.rejected }
                codes.append(UIImage(cgImage: image))
            }
            return render(codes, fingerprint: verified.fingerprint)
        }

        /// Tells the reader of the paper where Pact scans it.
        private static func instruction() -> String {
            let contacts = String(localized: requestsText("Contacts"))
            let manage = String(localized: requestsText("Manage devices and recovery"))
            let scan = String(localized: requestsText("Scan emergency copy"))
            return String(
                localized: requestsText(
                    "To use this copy, open Pact → \(contacts) → \(manage) → \(scan)."
                )
            )
        }

        static func render(_ codes: [UIImage], fingerprint: String) -> Data {
            let renderer = UIGraphicsPDFRenderer(bounds: page)
            let heading = String(localized: requestsText("Pact · Emergency revocation"))
            let warning = String(
                localized: requestsText(
                    "Anyone with this set can revoke the phone. Keep all pages together. Store them separately from the archive and key."
                )
            )
            let steps = instruction()
            let style: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: 12), .foregroundColor: UIColor.black,
            ]
            return renderer.pdfData { context in
                for (index, code) in codes.enumerated() {
                    let slot = index % 4
                    if slot == 0 {
                        context.beginPage()
                        (heading as NSString).draw(at: CGPoint(x: 36, y: 36), withAttributes: style)
                        (fingerprint as NSString).draw(
                            in: CGRect(x: 36, y: 59, width: 523, height: 56),
                            withAttributes: [
                                .font: UIFont.monospacedSystemFont(ofSize: 10, weight: .regular),
                                .foregroundColor: UIColor.black,
                            ]
                        )
                        (warning as NSString).draw(
                            in: CGRect(x: 36, y: 118, width: 523, height: 64),
                            withAttributes: style
                        )
                        (steps as NSString).draw(
                            in: CGRect(x: 36, y: 184, width: 523, height: 44),
                            withAttributes: style
                        )
                    }
                    let x = 36 + (slot % 2) * 270
                    let y = 229 + (slot / 2) * 306
                    context.cgContext.interpolationQuality = .none
                    code.draw(in: CGRect(x: x, y: y, width: 250, height: 250))
                    let number = "\(index + 1) / \(codes.count)"
                    (number as NSString).draw(
                        at: CGPoint(x: x + 100, y: y + 254),
                        withAttributes: style
                    )
                }
            }
        }
    }

    struct EmergencyExport: View {
        let model: SavedInbox
        let event: Data
        /// True while Pact makes the PDF or the user selects its place.
        @Binding var active: Bool
        @State private var document: TransferFile?
        @State private var busy = false
        @State private var failed = false
        @State private var consent = false

        var body: some View {
            Button {
                consent = true
            } label: {
                RevocationWay(
                    title: requestsText("Save printable emergency copy"),
                    symbol: "printer",
                    note: requestsText("Print it on a private printer. Keep all pages together.")
                )
            }
            .disabled(busy)
            .accessibilityIdentifier("code.print")
            .onChange(of: busy || document != nil) { _, next in active = next }
            .confirmationDialog(
                Text(requestsText("Save printable emergency copy")),
                isPresented: $consent
            ) {
                Button(requestsText("Save PDF")) { Task { await save() } }
            } message: {
                Text(
                    requestsText(
                        "Anyone with this set can revoke the phone. Keep all pages together. Store them separately from the archive and key."
                    )
                )
            }.modifier(TransferExport(document: $document))
            if busy { ProgressView() }
            if failed { DirectoryFailure(text: requestsText("Could not save the file.")) }
        }

        private func save() async {
            guard !busy else { return }
            let start = model.transferGeneration
            busy = true
            failed = false
            defer { busy = false }
            guard case .emergency(let bytes) = await model.readOperation(.emergencyCopy(event)),
                let pdf = try? await EmergencyPaper.make(bytes), start == model.transferGeneration
            else { failed = true; return }
            document = TransferFile(pdf, type: .paper)
        }
    }

    struct EmergencyRecovery: View {
        let scanner: PairingScanner
        @State private var scanning: ScanSession?
        @State private var record: EmergencyRecord?
        @State private var document: TransferFile?
        @State private var confirm = false
        @Environment(\.scenePhase) private var phase

        var body: some View {
            if let record {
                Text(
                    requestsText(
                        "Signature verified. Compare this phone ID with a separate trusted record."
                    )
                )
                Text(verbatim: record.fingerprint.inValueOrder()).font(.caption.monospaced())
                if let file = try? TrialTransfer.file(record.event, revocation: true) {
                    Button(requestsText("Share recovered revocation")) { confirm = true }
                        .confirmationDialog(
                            Text(requestsText("Share recovered revocation")),
                            isPresented: $confirm
                        ) {
                            Button(requestsText("Share a .pact file"), role: .destructive) {
                                TransferFile(file, type: .capsule).share()
                            }
                            Button(requestsText("Save a .pact file")) {
                                document = TransferFile(file, type: .capsule)
                            }
                        } message: {
                            Text(
                                requestsText(
                                    "Only distribute this file to revoke the lost phone. Each contact must verify and apply it separately."
                                )
                            )
                        }.modifier(TransferExport(document: $document))
                }
                Button(requestsText("Close")) { self.record = nil }
                    .onChange(of: phase) { _, next in if next == .background { self.record = nil } }
            } else {
                DirectoryRow(
                    title: requestsText("Scan emergency copy"),
                    symbol: "qrcode.viewfinder"
                ) { scanning = ScanSession(.emergency) }
                .sheet(item: $scanning) { session in
                    QrScan(
                        scanner: scanner,
                        session: session,
                        instruction: requestsText(
                            "Scan each printed code once. Scanning does not revoke a device."
                        )
                    ) { bytes in
                        guard let verified = try? EmergencyRecord(bytes) else { return false }
                        record = verified
                        return true
                    }
                    .systemAccent()
                }
            }
        }
    }
#endif
