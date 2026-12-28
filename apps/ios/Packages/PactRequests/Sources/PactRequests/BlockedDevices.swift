// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import PactCoreFFI
    import PactDesign
    import SwiftUI

    /// Blocked devices are not contacts. This screen shows them and lets the user remove a record.
    struct BlockedDevices: View {
        let model: SavedInbox
        let snapshot: JournalSnapshot
        @Environment(\.dismiss) private var dismiss

        var body: some View {
            let blocked = snapshot.devices.filter(\.blocked)
            List {
                if let failure = model.failure { DirectoryFailure(text: failure) }
                ForEach(blocked) { device in
                    Section {
                        VStack(alignment: .leading, spacing: 6) {
                            DeviceIdentity(
                                name: device.name,
                                fingerprint: device.fingerprint,
                                large: false
                            )
                        }
                        .privacySensitive()
                        RemoveDevice(model: model, device: device)
                    }
                }
            }
            .navigationTitle(Text(requestsText("Blocked devices")))
            .navigationBarTitleDisplayMode(.inline)
            .onChange(of: blocked.isEmpty) { _, empty in if empty { dismiss() } }
        }
    }

    /// The remove action, or the reason why the core keeps the record.
    struct RemoveDevice: View {
        let model: SavedInbox
        let device: SavedDevice
        @State private var confirming = false

        var body: some View {
            switch device.removal {
            case .allowed:
                Button(role: .destructive) {
                    confirming = true
                } label: {
                    SymbolRow(symbol: "trash") { Text(requestsText("Remove from this phone")) }
                        .foregroundStyle(Color(uiColor: .label))
                }
                .accessibilityIdentifier("directory.remove")
                .sheet(isPresented: $confirming) {
                    if model.snapshot != nil {
                        RemoveDeviceSheet(device: device) {
                            guard model.canSwitch else { return }
                            Task { await model.update(.remove(device.id)) }
                        }
                    }
                }
            case .linked:
                Text(
                    requestsText(
                        "Pact keeps this device because a link between two phones needs it."
                    )
                )
            case .retired:
                Text(
                    requestsText(
                        "Pact keeps this device because it was blocked in an earlier version of the app."
                    )
                )
            case .revoked:
                Text(
                    requestsText(
                        "Pact keeps this device because it has a signed revocation."
                    )
                )
            }
        }
    }

    /// The confirmation names the device, so it is a sheet with the privacy cover
    /// (docs/DESIGN.md §9.1).
    struct RemoveDeviceSheet: View {
        let device: SavedDevice
        let onRemove: () -> Void

        var body: some View {
            ConfirmationSheet(
                title: requestsText("Remove this device?"),
                message: requestsText(
                    "Pact deletes the device below with its requests, history and local name on this phone. The contact gets no message. To use the device again, block this phone on the other device and remove it from Blocked devices there, then pair again. If the other device cannot remove this phone, you cannot pair again. Records in encrypted archive files and in “Recovered data” stay."
                ),
                detail: device.name + "\n" + device.fingerprint,
                action: requestsText("Remove from this phone"),
                destructive: true,
                identifier: "directory.remove.confirm",
                onAction: onRemove
            )
            .privacyCover()
        }
    }
#endif
