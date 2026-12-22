// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import SwiftUI

    struct RevocationFile: View {
        let data: Data
        @Environment(\.nearbyScanner) private var scanner
        @State private var document: TransferFile?
        @State private var nearby = false

        var body: some View {
            if let bytes = try? TrialTransfer.file(data, revocation: true) {
                Group {
                    Text(
                        requestsText(
                            "Anyone with this code can revoke this device. Keep it in a safe place on another device."
                        )
                    )
                    Button(requestsText("Save Pact file")) {
                        document = TransferFile(bytes, type: .capsule)
                    }
                    Button(requestsText("Share Pact file")) {
                        TransferFile(bytes, type: .capsule).share()
                    }
                    if scanner != nil {
                        Button(requestsText("Send via Bluetooth")) { nearby = true }
                    }
                }
                .modifier(TransferExport(document: $document))
                .sheet(isPresented: $nearby) {
                    if let scanner {
                        NearbyTransfer(scanner: scanner, send: { bytes }).systemAccent()
                    }
                }
            }
        }
    }
#endif
