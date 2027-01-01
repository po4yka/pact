// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Foundation
    internal import PactTrialBindings

    extension SavedDevice {
        init(_ value: TrialSavedDevice) {
            let removal: Removal =
                switch value.removal {
                case .allowed: .allowed
                case .revoked: .revoked
                case .linked: .linked
                case .retired: .retired
                }
            self.init(
                id: value.relationshipId,
                name: value.deviceName,
                fingerprint: value.deviceId,
                blocked: value.blocked,
                removal: removal
            )
        }
    }

    extension SavedContact {
        init(_ value: TrialContact) {
            self.init(
                id: value.relationshipId,
                name: value.deviceName,
                fingerprint: value.deviceId,
                remote: value.remote?.method,
                verifiedAt: value.remote.map {
                    Date(timeIntervalSince1970: Double($0.verifiedMillis) / 1000)
                },
                localAlias: value.localAlias
            )
            biometricKey = ContactBiometricKey(value.biometricKey)
        }
    }

    extension JournalRecord {
        init(_ value: TrialHistory) {
            let state: Status =
                switch value.status {
                case .pending: .pending
                case .reviewing: .reviewing
                case .approved: .approved
                case .declined: .declined
                case .cancelled: .cancelled
                case .expired: .expired
                case .revoked: .revoked
                case .invalid: .invalid
                }
            self.init(
                historyRef: value.historyRef,
                relationship: value.relationshipId,
                device: value.deviceName,
                fingerprint: value.deviceId,
                incoming: value.incoming,
                created: Date(timeIntervalSince1970: Double(value.createdMillis) / 1000),
                status: state,
                intent: ApprovalIntent(value.kind),
                extra: value.extra.map(ApprovalTerms.init),
                payment: value.payment.map(PaymentClaimText.init),
                remote: value.remote?.method
            )
        }
    }

    extension SavedContact {
        init(_ value: TrialContact, exchange: TrialExchange) throws {
            self.init(value)
            let access = try exchange.requestAccess(relationshipId: value.relationshipId)
            requestKinds = Set(access.kinds.map(ApprovalIntent.init))
            opensAt = access.opensMillis.map(Date.milliseconds)
        }
    }
#endif
