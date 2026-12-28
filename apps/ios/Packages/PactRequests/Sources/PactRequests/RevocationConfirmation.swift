// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// Both paste and file import confirm the target returned by the core.
struct RevocationConfirmation: ViewModifier {
    let model: SavedInbox
    @Binding var preview: RevocationPreview?
    var onConfirm: () -> Void = {}
    /// Gets the blocked device after the core saved the change, or nil when it did not.
    var onFinish: (RevocationPreview?) -> Void = { _ in }

    func body(content: Content) -> some View {
        content
            .sheet(
                isPresented: Binding(
                    get: { preview != nil && model.snapshot != nil },
                    set: { if !$0 { preview = nil } }
                )
            ) {
                if let preview, model.snapshot != nil {
                    RevocationSheet(preview: preview) {
                        guard self.preview == preview, model.canSwitch else { return }
                        onConfirm()
                        Task {
                            let applied = await model.update(.applyRevocation(preview))
                            onFinish(applied ? preview : nil)
                        }
                    }
                    .privacyCover()
                }
            }
            .onChange(of: model.snapshot == nil) { _, locked in
                if locked { preview = nil }
            }
    }
}

/// The device of a signed revocation, and what the block does.
struct RevocationSheet: View {
    let preview: RevocationPreview
    let onBlock: () -> Void

    var body: some View {
        ConfirmationSheet(
            title: requestsText("Apply this signed revocation?"),
            action: requestsText("Block this device"),
            destructive: true,
            identifier: "revocation.confirm",
            onAction: onBlock
        ) {
            Section { RevocationDevice(preview: preview) }
            Section {
                RevocationNote(
                    symbol: "signature",
                    title: requestsText("Pact verified the signature"),
                    text: requestsText(
                        "The signature belongs to this device. It does not show who sent you the code."
                    )
                )
                RevocationNote(
                    symbol: "nosign",
                    title: requestsText("This phone will block the device"),
                    text: requestsText(
                        "Pact will cancel open requests with it. Other phones will not receive this change. You cannot undo this. This phone will not pair with this device again."
                    )
                )
            }
        }
        .systemAccent()
    }
}

/// The blocked device, after the core saved the change.
struct RevocationResult: View {
    let preview: RevocationPreview
    let close: () -> Void

    var body: some View {
        Section { RevocationDevice(preview: preview) }
        Section {
            StatusView(TrustStatePresentation.revoked.content)
                .listRowSeparator(.hidden)
                .statusRow()
        }
        .listSectionSpacing(0)
        Section {
            RevocationNote(
                symbol: "info.circle",
                title: requestsText("Pact blocked the device on this phone"),
                text: requestsText(
                    "Pact canceled open requests with it. Other phones did not receive this change. Other people who saved this device, and your other phones, must check the code themselves."
                )
            )
            .listRowBackground(Color.clear)
        }
        Section {
            ConfirmationButton(
                title: requestsText("Done"),
                identifier: "revocation.done",
                action: close
            )
        }
    }
}

/// The name and the fingerprint that the user compares before the block.
private struct RevocationDevice: View {
    let preview: RevocationPreview

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SymbolRow(symbol: "iphone") {
                DeviceName(
                    name: preview.name,
                    source: requestsText("Device name (self-reported)")
                )
            }
            FingerprintBlock(fingerprint: preview.fingerprint, copyOwner: preview.name).cardBox()
        }
        .padding(.vertical, 4)
        .fixedSize(horizontal: false, vertical: true)
        .foregroundStyle(Color(uiColor: .label))
    }
}

/// A fact about a revocation: a title and the text below it.
struct RevocationNote: View {
    let symbol: String
    let title: LocalizedStringResource
    let text: LocalizedStringResource

    var body: some View {
        SymbolRow(symbol: symbol) {
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.headline).accessibilityAddTraits(.isHeader)
                Text(text).font(.subheadline)
            }
        }
        .foregroundStyle(Color(uiColor: .label))
    }
}
