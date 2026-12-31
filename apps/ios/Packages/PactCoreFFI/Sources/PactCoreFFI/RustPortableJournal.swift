// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    import PactTrialBindings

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
        init(_ value: TrialRecovery, plan: TrialReplacement?) {
            self.init(
                replacement: plan.map {
                    ReplacementPlan(
                        sourceName: $0.sourceName,
                        sourceID: $0.sourceId,
                        replacementID: $0.replacementId,
                        remainingIDs: $0.remainingIds
                    )
                },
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

    extension RustTrialEngine {
        func remoteStage() async throws(TrialFailure) -> String {
            try await run { try $0.remoteStage() }
        }
    }
#endif
