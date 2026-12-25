// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import SwiftUI

    /// The sheet belongs to one row. A sheet on the group opens once for each row, then closes.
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
                    Button(requestsText("Save a .pact file")) {
                        document = TransferFile(bytes, type: .capsule)
                    }
                    Button(requestsText("Share a .pact file")) {
                        TransferFile(bytes, type: .capsule).share()
                    }
                    if let scanner {
                        Button(requestsText("Send via Bluetooth")) { nearby = true }
                            .sheet(isPresented: $nearby) {
                                NearbyTransfer(scanner: scanner, send: { bytes }).systemAccent()
                            }
                    }
                }
                .modifier(TransferExport(document: $document))
            }
        }
    }
#endif
