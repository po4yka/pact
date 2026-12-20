// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Foundation
    internal import PactTrialBindings

    final class JournalBridge: TrialStore {
        private let journal: any TrialJournal

        init(_ journal: any TrialJournal) {
            self.journal = journal
        }

        func load() throws -> Data {
            do { return try journal.load() } catch { throw TrialError.Unavailable }
        }

        func commit(expected: Data, next: Data) throws {
            do {
                try journal.commit(expected: expected, next: next)
            } catch let failure as TrialFailure {
                throw TrialError(failure)
            } catch {
                throw TrialError.OutcomeUnknown
            }
        }

        func bootId() throws -> String { journal.bootID() }
    }

    final class ManagementBridge: TrialManagement {
        private let signer: any TrialManagementSigner

        init(_ signer: any TrialManagementSigner) {
            self.signer = signer
        }

        func signManagementClassic(message: Data, step: TrialStep) throws -> Data {
            do { return try signer.managementClassic(message, step: AuthorizationStep(step)) } catch
            { throw TrialError(error) }
        }

        func signManagementQuantum(message: Data, step: TrialStep) throws -> Data {
            do { return try signer.managementQuantum(message, step: AuthorizationStep(step)) } catch
            { throw TrialError(error) }
        }
    }

    extension RustTrialEngine: SavedTrialEngine {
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
                }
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
                case .contactCheck, .claimConfirmation: throw TrialError.Rejected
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

        private static func select(_ id: Data, exchange: TrialExchange) throws
            -> (selected: ResumedContact?, pausedRelationship: Data?)
        {
            let rotation = try DeviceRotation(exchange.currentRotation(relationshipId: id))
            let waiting = try exchange.deviceRotation().pending.contains(id)
            if rotation.requestsPaused || waiting {
                try exchange.beginPairing()
                return (nil, id)
            }
            let resumed = try exchange.select(relationshipId: id)
            let selected = ResumedContact(
                contact: SavedContact(resumed.contact),
                pending: resumed.pending,
                outgoing: resumed.outgoing,
                review: resumed.review.map(ApprovalReview.init),
                reply: resumed.reply
            )
            return (selected, nil)
        }

        func perform(_ action: JournalAction) async throws(TrialFailure) -> JournalSnapshot {
            let signer = management
            return try await run { exchange in
                var selected: ResumedContact?
                var pausedRelationship: Data?
                var event: Data?
                var preview: RevocationPreview?
                switch action {
                case .list: break
                case .setAlias(let id, let alias):
                    try exchange.setContactAlias(relationshipId: id, alias: alias)
                case .pair: try exchange.beginPairing()
                case .select(let id):
                    (selected, pausedRelationship) = try Self.select(id, exchange: exchange)
                case .cancel: try exchange.cancelPending()
                case .revoke(let id): try exchange.revoke(relationshipId: id)
                case .clearHistory: try exchange.clearHistory()
                case .createRevocation:
                    guard let signer else { throw TrialError.Unavailable }
                    event = try exchange.selfRevocation(signer: ManagementBridge(signer))
                case .previewRevocation(let data):
                    let target = try exchange.previewRevocation(event: data)
                    preview = RevocationPreview(
                        event: data,
                        relationship: target.relationshipId,
                        name: target.deviceName,
                        fingerprint: target.deviceId
                    )
                case .applyRevocation(let reviewed):
                    try exchange.applyRevocation(event: reviewed.event, target: reviewed.target)
                }
                return JournalSnapshot(
                    contacts: try exchange.contacts().map(SavedContact.init),
                    hasIdentity: try exchange.hasIdentity(),
                    records: try exchange.history().map(JournalRecord.init),
                    selected: selected,
                    pausedRelationship: pausedRelationship,
                    recoveryTasks: try exchange.recoveryTasks().map(RecoveryTask.init),
                    revocation: event,
                    revocationPreview: preview
                )
            }
        }
    }

    private extension RecoveryTask {
        init(_ value: TrialRecoveryTask) {
            relationship = value.relationshipId
            kind =
                switch value.kind {
                case .review: .review
                case .awaitReply: .awaitReply
                case .resendRequest: .resendRequest
                case .resendReply: .resendReply
                case .remotePairing: .remotePairing
                case .rotation: .rotation
                case .introduction: .introduction
                }
        }
    }

    private extension RevocationPreview {
        var target: TrialRevocationTarget {
            TrialRevocationTarget(
                relationshipId: relationship,
                deviceName: name,
                deviceId: fingerprint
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
