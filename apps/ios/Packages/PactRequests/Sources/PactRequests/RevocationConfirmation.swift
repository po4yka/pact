// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// Both paste and file import confirm the target returned by the core.
struct RevocationConfirmation: ViewModifier {
    let model: SavedInbox
    @Binding var preview: RevocationPreview?
    var onConfirm: () -> Void = {}

    func body(content: Content) -> some View {
        content
            .sheet(
                isPresented: Binding(
                    get: { preview != nil && model.snapshot != nil },
                    set: { if !$0 { preview = nil } }
                )
            ) {
                if let preview, model.snapshot != nil {
                    ConfirmationSheet(
                        title: requestsText("Apply this signed revocation?"),
                        message: requestsText(
                            "Pact verified the signature. This phone will block the device below and cancel open requests with it. You cannot undo this. This phone will not pair with this device ID again."
                        ),
                        detail: preview.name + "\n" + preview.fingerprint,
                        action: requestsText("Block this device"),
                        destructive: true,
                        identifier: "revocation.confirm"
                    ) {
                        guard self.preview == preview, model.canSwitch else { return }
                        onConfirm()
                        Task { await model.update(.applyRevocation(preview)) }
                    }
                    .privacyCover()
                    .systemAccent()
                }
            }
            .onChange(of: model.snapshot == nil) { _, locked in
                if locked { preview = nil }
            }
    }
}

/// The paste button for a signed revocation of a lost device.
struct RevocationPaste: View {
    let model: SavedInbox
    let onPreview: (RevocationPreview?) -> Void

    var body: some View {
        PasteButton(payloadType: String.self) { values in
            let text = values.first
            Task { @MainActor in
                onPreview(await model.previewRevocation(text.flatMap(RevocationText.decode)))
            }
        }
        .systemAccent()
    }
}
