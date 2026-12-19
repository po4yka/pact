// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    import PactTrialBindings

    extension RustTrialEngine {
        func portable(_ action: PortableAction, deviceName: String) async throws(TrialFailure)
            -> PortableResult
        {
            let signer = management
            return try await run { exchange in
                switch action {
                case .links:
                    return try .links(exchange.deviceLinks().map(DeviceLink.init))
                case .proof(let id):
                    guard let signer else { throw TrialError.Unavailable }
                    let proof = try exchange.deviceProof(
                        relationshipId: id,
                        signer: ManagementBridge(signer)
                    )
                    return .proof(proof)
                case .admit(let id, let proof):
                    guard let signer else { throw TrialError.Unavailable }
                    let event = try exchange.admitDevice(
                        relationshipId: id,
                        proof: proof,
                        signer: ManagementBridge(signer)
                    )
                    return .admission(event)
                case .accept(let event):
                    try exchange.acceptDevice(event: event)
                    return try .links(exchange.deviceLinks().map(DeviceLink.init))
                case .export(let haptics):
                    let archive = try exchange.exportArchive(haptics: haptics)
                    return .archive(file: archive.file, key: archive.recoveryKey)
                case .restore(let file, let key):
                    let data = try exchange.restoreArchive(
                        file: file,
                        recoveryKey: key,
                        deviceName: deviceName
                    )
                    return .recovered(ArchivedData(data))
                case .recovered:
                    return try .recovered(ArchivedData(exchange.recoveredData()))
                case .clear:
                    try exchange.clearRecoveredData()
                    return try .recovered(ArchivedData(exchange.recoveredData()))
                }
            }
        }
    }

    extension DeviceLink {
        init(_ value: TrialDeviceLink) {
            self.init(
                primary: value.primaryName + "\n" + value.primaryId,
                secondary: value.secondaryName + "\n" + value.secondaryId,
                event: value.event
            )
        }
    }

    extension ArchivedData {
        init(_ value: TrialRecovery) {
            self.init(
                contacts: value.contacts.map {
                    ArchivedContact(
                        name: $0.deviceName,
                        fingerprint: $0.deviceId,
                        revoked: $0.revoked
                    )
                },
                history: value.history.map(JournalRecord.init),
                haptics: value.haptics.map { $0 ? .enabled : .disabled }
            )
        }
    }
#endif
