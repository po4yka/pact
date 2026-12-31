// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Foundation
    internal import PactTrialBindings

    extension RustTrialEngine: SavedTrialEngine {
        func reopened() async throws(TrialFailure) -> any SavedTrialEngine {
            guard let management, let journal else { throw .unavailable }
            exchange.lock()
            return try await TrialEngines.persistent(
                signer: management,
                journal: journal,
                authorizationPrompts: authorizationPrompts
            )
        }

        func requestDeferred(_ payment: PaymentDraft?) async throws(TrialFailure) -> Data {
            try await run { exchange in
                if let payment {
                    return try exchange.requestPaymentDeferred(payment: TrialPayment(payment))
                }
                return try exchange.requestDeferred()
            }
        }

        func requestAction(_ terms: ApprovalTerms) async throws(TrialFailure) -> Data {
            try await run { exchange in
                let value: TrialReviewTerms
                switch terms {
                case .family(let action): value = .actionApproval(action: action.binding)
                case .device(.admission, let target):
                    value = .deviceAdmission(device: target.binding)
                case .device(.revocation, let target):
                    value = .deviceRevocation(device: target.binding)
                case .contactCheck, .claimConfirmation, .detailsConfirmation, .paymentOpinion:
                    throw TrialError.Rejected
                }
                return try exchange.requestAction(terms: value)
            }
        }

        func portable(_ action: PortableAction, deviceName: String) async throws(TrialFailure)
            -> PortableResult
        {
            let signer = management
            return try await run { exchange in
                try Self.resolve(action, deviceName: deviceName, signer: signer, exchange: exchange)
            }
        }

        private static func resolve(
            _ action: PortableAction,
            deviceName: String,
            signer: (any TrialManagementSigner)?,
            exchange: TrialExchange
        ) throws -> PortableResult {
            switch action {
            case .pendingCount, .changeTrust, .trustHistory, .inspectTrust, .applyTrust:
                return try trustAction(action, signer: signer, exchange: exchange)
            case .emergencyCopy(let event):
                return try .emergency(exchange.emergencyCopy(event: event))
            case .notificationInvitation(let id):
                let value = try exchange.notificationInvitation(relationshipId: id)
                return .invitation(code: value.code, tag: value.tag)
            case .notificationTag(let id, let code, let packet):
                return try .notificationTag(
                    exchange.notificationTag(relationshipId: id, code: code, pendingPacket: packet)
                )
            case .sender(let packet):
                return try .sender(exchange.deliveryContact(packet: packet))
            case .remote(let command, let input, let channel, let witness):
                guard let signer else { throw TrialError.Unavailable }
                let name = command == .create || command == .open ? deviceName : channel
                return try command.apply(exchange, input, name, witness, signer)
            case .deviceKeys, .rotateDevice, .rotation, .startRotation, .advanceRotation:
                return try rotation(action, signer: signer, exchange: exchange)
            case .introduceContact, .previewIntroduction, .advanceIntroduction,
                .currentIntroduction, .cancelIntroduction:
                return try introduction(action, signer: signer, exchange: exchange)
            case .circle, .membership, .report, .inspectReport, .applyReport:
                return try circle(action, signer: signer, exchange: exchange)
            case .inspectDevice, .links, .proof, .admit, .accept:
                return try enrollment(action, signer: signer, exchange: exchange)
            case .checkLostDevice(let event):
                return try .checkedLostDevice(exchange.checkLostDevice(event: event))
            case .export(let haptics):
                let archive = try exchange.exportArchive(haptics: haptics)
                return try .archive(file: archive.file(), key: archive.takeRecoveryKey())
            case .restore(let file, let key):
                let data = try exchange.restoreArchive(
                    file: file,
                    recoveryKey: key,
                    deviceName: deviceName
                )
                return try .recovered(ArchivedData(data, plan: exchange.replacementPlan()))
            case .recovered:
                return try .recovered(
                    ArchivedData(exchange.recoveredData(), plan: exchange.replacementPlan())
                )
            case .clear:
                try exchange.clearRecoveredData()
                return try .recovered(
                    ArchivedData(exchange.recoveredData(), plan: exchange.replacementPlan())
                )
            }
        }

    }

    extension RustTrialEngine {
        private static func rotation(
            _ action: PortableAction,
            signer: (any TrialManagementSigner)?,
            exchange: TrialExchange
        ) throws -> PortableResult {
            switch action {
            case .deviceKeys:
                return try .deviceKeys(ReceiveGeneration(exchange.deviceRotation()))
            case .rotateDevice(let emergency):
                return try .deviceKeys(
                    ReceiveGeneration(exchange.startDeviceRotation(emergency: emergency))
                )
            case .rotation(let id):
                return try .rotation(DeviceRotation(exchange.currentRotation(relationshipId: id)))
            case .startRotation(let id):
                guard let signer else { throw TrialError.Unavailable }
                return try .rotation(
                    DeviceRotation(
                        exchange.startRotation(relationshipId: id, signer: ManagementBridge(signer))
                    )
                )
            case .advanceRotation(let id, let bytes):
                guard let signer else { throw TrialError.Unavailable }
                return try .rotation(
                    DeviceRotation(
                        exchange.advanceRotation(
                            relationshipId: id,
                            packet: bytes,
                            signer: ManagementBridge(signer)
                        )
                    )
                )
            default: throw TrialError.Rejected
            }
        }

        private static func introduction(
            _ action: PortableAction,
            signer: (any TrialManagementSigner)?,
            exchange: TrialExchange
        ) throws -> PortableResult {
            switch action {
            case .introduceContact(let secondary, let contact):
                guard let signer else { throw TrialError.Unavailable }
                return try .introduction(
                    ContactIntroduction(
                        exchange.introduceContact(
                            secondaryId: secondary,
                            contactId: contact,
                            signer: ManagementBridge(signer)
                        )
                    )
                )
            case .previewIntroduction(let id, let bytes):
                return try .introduction(
                    ContactIntroduction(exchange.previewIntroduction(primaryId: id, packet: bytes))
                )
            case .advanceIntroduction(let id, let bytes):
                guard let signer else { throw TrialError.Unavailable }
                return try .introduction(
                    ContactIntroduction(
                        exchange.advanceIntroduction(
                            primaryId: id,
                            packet: bytes,
                            signer: ManagementBridge(signer)
                        )
                    )
                )
            case .currentIntroduction:
                return try .introduction(
                    exchange.currentIntroduction().map(ContactIntroduction.init)
                )
            case .cancelIntroduction:
                try exchange.cancelIntroduction()
                return .introduction(nil)
            default: throw TrialError.Rejected
            }
        }

        private static func circle(
            _ action: PortableAction,
            signer: (any TrialManagementSigner)?,
            exchange: TrialExchange
        ) throws -> PortableResult {
            switch action {
            case .circle:
                return try .circle(exchange.circleMembers().map(CircleMember.init))
            case .membership(let id, let enabled):
                try exchange.setCircleMember(id: id, enabled: enabled)
                return try .circle(exchange.circleMembers().map(CircleMember.init))
            case .report(let peer, let subject):
                guard let signer else { throw TrialError.Unavailable }
                return try .report(
                    exchange.trustUpdate(
                        peer: peer,
                        subject: subject,
                        signer: ManagementBridge(signer)
                    )
                )
            case .inspectReport(let peer, let bytes):
                let report = try exchange.inspectTrustUpdate(peer: peer, packet: bytes)
                return .inspected(
                    CircleReport(
                        subject: CircleMember(report.subject),
                        issued: Date(timeIntervalSince1970: Double(report.issuedMillis) / 1000),
                        revocation: report.revocation
                    )
                )
            case .applyReport(let peer, let subject, let bytes):
                try exchange.applyTrustUpdate(peer: peer, subject: subject, packet: bytes)
                return try .circle(exchange.circleMembers().map(CircleMember.init))
            default: throw TrialError.Rejected
            }
        }

        private static func enrollment(
            _ action: PortableAction,
            signer: (any TrialManagementSigner)?,
            exchange: TrialExchange
        ) throws -> PortableResult {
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
            case .inspectDevice(let event):
                return try .linkPreview(DeviceLink(exchange.inspectDevice(event: event)))
            case .accept(let event):
                try exchange.acceptDevice(event: event)
                return try .links(exchange.deviceLinks().map(DeviceLink.init))
            default: throw TrialError.Rejected
            }
        }

        private static func contacts(of exchange: TrialExchange) throws -> [SavedContact] {
            try exchange.contacts().map { try SavedContact($0, exchange: exchange) }
        }

        /// The actions that change only what this device shows about a contact.
        private static func note(_ action: JournalAction, in exchange: TrialExchange) throws {
            switch action {
            case .setAlias(let id, let alias):
                try exchange.setContactAlias(relationshipId: id, alias: alias)
            case .stopExpectingBiometricKey(let id):
                try exchange.stopExpectingBiometricKey(relationshipId: id)
            default: break
            }
        }

        private static func select(_ id: Data, signer: any TrialSigner, exchange: TrialExchange)
            throws -> (selected: ResumedContact?, pausedRelationship: Data?)
        {
            let rotation = try DeviceRotation(exchange.currentRotation(relationshipId: id))
            let waiting = try exchange.deviceRotation().pending.contains(id)
            if rotation.requestsPaused || waiting {
                try exchange.beginPairing()
                return (nil, id)
            }
            let resumed = try exchange.select(relationshipId: id)
            let selected = ResumedContact(
                contact: try SavedContact(resumed.contact, exchange: exchange),
                pending: resumed.pending,
                outgoing: resumed.outgoing,
                review: resumed.review.map { ApprovalReview($0, signer: signer) },
                reply: resumed.reply
            )
            return (selected, nil)
        }

        func perform(_ action: JournalAction) async throws(TrialFailure) -> JournalSnapshot {
            let signer = management
            let approvals = self.signer
            return try await run { exchange in
                var found: (selected: ResumedContact?, pausedRelationship: Data?) = (nil, nil)
                var event: Data?
                var preview: RevocationPreview?
                switch action {
                case .list: break
                case .setAlias, .stopExpectingBiometricKey: try Self.note(action, in: exchange)
                case .pair: try exchange.beginPairing()
                case .select(let id):
                    found = try Self.select(id, signer: approvals, exchange: exchange)
                case .cancel: try exchange.cancelPending()
                case .revoke(let id): try exchange.revoke(relationshipId: id)
                case .remove(let id): try exchange.removeDevice(relationshipId: id)
                case .clearHistory: try exchange.clearHistory()
                case .createRevocation:
                    guard let signer else { throw TrialError.Unavailable }
                    event = try exchange.selfRevocation(signer: ManagementBridge(signer))
                case .previewRevocation(let data):
                    let target = try exchange.previewRevocation(event: data)
                    preview = RevocationPreview(event: data, target: target)
                case .applyRevocation(let reviewed):
                    try exchange.applyRevocation(event: reviewed.event, target: reviewed.target)
                }
                let contacts = try Self.contacts(of: exchange)
                let hasIdentity = try exchange.hasIdentity()
                let records = try exchange.history().map(JournalRecord.init)
                let tasks = try exchange.recoveryTasks().map(RecoveryTask.init)
                return JournalSnapshot(
                    contacts: contacts,
                    hasIdentity: hasIdentity,
                    records: records,
                    selected: found.selected?.checked(against: tasks),
                    pausedRelationship: found.pausedRelationship,
                    remoteStage: try exchange.remoteStage(),
                    recoveryTasks: tasks,
                    devices: try exchange.savedDevices().map(SavedDevice.init),
                    revocation: event,
                    revocationPreview: preview
                )
            }
        }
    }

    private extension RevocationPreview {
        init(event: Data, target: TrialRevocationTarget) {
            self.init(
                event: event,
                relationship: target.relationshipId,
                name: target.deviceName,
                fingerprint: target.deviceId
            )
        }

        var target: TrialRevocationTarget {
            TrialRevocationTarget(
                relationshipId: relationship,
                deviceName: name,
                deviceId: fingerprint
            )
        }
    }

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
#endif
