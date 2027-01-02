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

        func previewAction(_ draft: ActionDraft) async throws(TrialFailure) -> ApprovalTerms {
            try await run { exchange in
                switch draft {
                case .family(let action):
                    return .family(FamilyAction(try trialActionPreview(action: action.binding)))
                case .device(let change, let id):
                    let target = try exchange.deviceTarget(relationshipId: id)
                    return .device(change, DeviceTarget(target))
                case .details, .opinion:
                    return ApprovalTerms(
                        try trialTermsPreview(terms: TrialReviewTerms(open: draft))
                    )
                }
            }
        }

        func requestTerms(_ draft: ActionDraft, deferred: Bool)
            async throws(TrialFailure) -> Data
        {
            try await run { exchange in
                try exchange.requestTerms(
                    terms: TrialReviewTerms(open: draft),
                    deferred: deferred
                )
            }
        }

        func remoteStage() async throws(TrialFailure) -> String {
            try await run { try $0.remoteStage() }
        }

        func handoff() async throws(TrialFailure) -> Data? {
            try await run { try $0.handoff() }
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

        func perform(_ action: JournalAction) async throws(TrialFailure) -> JournalSnapshot {
            let signer = management
            let approvals = self.signer
            return try await run { exchange in
                var target: Data?
                var event: Data?
                var preview: RevocationPreview?
                switch action {
                case .list: break
                case .setAlias, .stopExpectingBiometricKey: try Self.note(action, in: exchange)
                case .pair: try exchange.beginPairing()
                case .select(let id): target = id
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
                return JournalSnapshot(
                    try exchange.snapshot(relationshipId: target),
                    target: target,
                    signer: approvals,
                    revocation: event,
                    preview: preview
                )
            }
        }
    }

    private extension JournalSnapshot {
        init(
            _ value: TrialSnapshot,
            target: Data?,
            signer: any TrialSigner,
            revocation: Data?,
            preview: RevocationPreview?
        ) {
            let contacts = value.contacts.map { SavedContact($0) }
            let tasks = value.tasks.map(RecoveryTask.init)
            let selected = value.selected.flatMap { resumed in
                contacts.first { $0.id == resumed.contact.relationshipId }.map {
                    ResumedContact(
                        contact: $0,
                        pending: resumed.pending,
                        outgoing: resumed.outgoing,
                        review: resumed.review.map { ApprovalReview($0, signer: signer) },
                        reply: resumed.reply
                    )
                }
            }
            self.init(
                contacts: contacts,
                hasIdentity: value.hasIdentity,
                records: value.history.map(JournalRecord.init),
                selected: selected?.checked(against: tasks),
                pausedRelationship: value.paused ? target : nil,
                remoteStage: value.remoteStage,
                recoveryTasks: tasks,
                devices: value.devices.map(SavedDevice.init),
                revocation: revocation,
                revocationPreview: preview
            )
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
#endif
