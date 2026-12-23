// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Synchronization
    import Testing

    @testable import PactCoreFFI

    private final class Storage: TrialJournal {
        let state = Mutex(Data())

        let closed = Mutex(false)
        func close() { closed.withLock { $0 = true } }
        func bootID() -> String { "boot" }
        func load() throws -> Data { state.withLock { $0 } }

        func commit(expected: Data, next: Data) throws {
            try state.withLock {
                guard $0 == expected else { throw TrialFailure.stale }
                $0 = next
            }
        }
    }

    @Suite(.enabled(if: TrialEngines.isCompiled, "Needs the trial XCFramework"))
    struct JournalTests {
        private let first = Storage()
        private let second = Storage()
        private let signer: SoftwareTrialSigner
        private let other: SoftwareTrialSigner

        init() throws {
            signer = try SoftwareTrialSigner()
            other = try SoftwareTrialSigner()
        }

        func open(_ isFirst: Bool) async throws -> any SavedTrialEngine {
            try await TrialEngines.persistent(
                signer: isFirst ? signer : other,
                journal: isFirst ? first : second,
                authorizationPrompts: 2
            )
        }

        func pair(_ a: any SavedTrialEngine, _ b: any SavedTrialEngine) async throws -> Data {
            _ = try await a.perform(.pair)
            _ = try await b.perform(.pair)
            let offerA = try await a.offer(deviceName: "A")
            let offerB = try await b.offer(deviceName: "B")
            let codeA = try await a.compare(peer: offerB)
            let codeB = try await b.compare(peer: offerA)
            #expect(codeA.groups == codeB.groups)
            let introA = try await a.introduce()
            let introB = try await b.introduce()
            let secondA = try await a.inspect(introduction: introB)
            let secondB = try await b.inspect(introduction: introA)
            #expect(secondA.groups == secondB.groups)
            try await a.pair()
            try await b.pair()
            let list = try await a.perform(.list)
            return try #require(list.contacts.first?.id)
        }

        /// The first offer saves the name in the card of the device. The journal keeps the card, so
        /// a later offer after a restart has the first name.
        @Test func theFirstDeviceNameStaysAfterARestart() async throws {
            let a = try await open(true)
            _ = try await a.perform(.pair)
            let first = try await a.offer(deviceName: "Anna’s iPhone")
            a.lock()
            let reopened = try await open(true)
            let state = try await reopened.perform(.pair)
            #expect(state.hasIdentity)
            #expect(try await reopened.offer(deviceName: "Other name") == first)
            let b = try await open(false)
            _ = try await b.perform(.pair)
            _ = try await b.offer(deviceName: "B")
            #expect(try await b.compare(peer: first).deviceName == "Anna’s iPhone")
        }

        @Test func localAliasDoesNotReplaceTheNameOrChangeThePeer() async throws {
            let a = try await open(true)
            let b = try await open(false)
            let id = try await pair(a, b)
            let annotated = try await a.perform(.setAlias(id, "Личный"))
            #expect(annotated.contacts.first?.localAlias == "Личный")
            #expect(annotated.contacts.first?.name == "B")
            #expect(try await b.perform(.list).contacts.first?.localAlias == nil)
            a.lock()
            let reopened = try await open(true)
            #expect(
                try await reopened.perform(.select(id)).selected?.contact.localAlias == "Личный"
            )
            #expect(
                try await reopened.perform(.setAlias(id, nil)).contacts.first?.localAlias == nil
            )
        }

        @Test(arguments: [FamilyAction.Kind.collectChild, .handOverKeys])
        func familyActionsKeepTheReviewedTermsAcrossRestart(kind: FamilyAction.Kind) async throws {
            let a = try await open(true)
            var b = try await open(false)
            let id = try await pair(a, b)
            var action = FamilyAction()
            action.kind = kind
            action.subject = "Alice"
            action.place = "School"
            action.atUTC = "2027-02-29 15:30"
            let invalid = ActionDraft.family(action)
            await #expect(throws: TrialFailure.rejected) { try await a.previewAction(invalid) }
            #expect(signer.steps.isEmpty)
            action.atUTC = "2028-02-29 15:30"
            let checked = try await a.previewAction(.family(action))
            #expect(checked == .family(action))
            #expect(!String(reflecting: checked).contains(action.subject))
            let packet = try await a.requestAction(checked)
            let incoming = try await b.review(capsule: packet)
            #expect(incoming.terms == checked)
            guard case .pendingCount(1) = try await b.portable(.pendingCount, deviceName: "B"),
                case .pendingCount(0) = try await a.portable(.pendingCount, deviceName: "A")
            else { Issue.record("Count only incoming reviews"); return }
            b.lock()
            b = try await open(false)
            let selection = try await b.perform(.select(id))
            let review = try #require(selection.selected?.review)
            #expect(review.terms == checked)
            let reply = try await b.decide(review.operationID, decision: .approve)
            guard case .pendingCount(0) = try await b.portable(.pendingCount, deviceName: "B")
            else { Issue.record("Completed review retained"); return }
            let result = try await a.accept(reply: reply)
            #expect(result.decision == .approve)
            #expect(
                result.facts.contains {
                    $0.subject == .meaning(intent: .actionApproval, decision: .approve)
                }
            )
            let list = try await a.perform(.list)
            #expect(list.records.first?.intent == .actionApproval)
            #expect(list.records.first?.extra == checked)
        }

        @Test(arguments: [DeviceChange.admission, .revocation])
        func deviceConsentPreservesThePairing(change: DeviceChange) async throws {
            let a = try await open(true)
            let b = try await open(false)
            let id = try await pair(a, b)
            let initial = try await a.perform(.list)
            let terms = try await a.previewAction(.device(change, relationshipID: id))
            guard case .device(let proposed, let target) = terms else {
                Issue.record("Missing target"); return
            }
            #expect(proposed == change)
            #expect(target.deviceID == initial.contacts.first?.fingerprint)
            #expect(target.bundleHash.filter { $0 != " " }.count == 128)
            #expect(!String(reflecting: terms).contains(target.deviceID))
            let packet = try await a.requestAction(terms)
            let review = try await b.review(capsule: packet)
            #expect(review.terms == terms)
            let reply = try await b.decide(review.operationID, decision: .approve)
            let outcome = try await a.accept(reply: reply)
            #expect(outcome.decision == .approve)
            let list = try await a.perform(.list)
            #expect(list.contacts == initial.contacts)
            #expect(list.records.first?.extra == terms)
            #expect(
                list.records.first?.intent
                    == (change == .admission ? .deviceAdmission : .deviceRevocation)
            )
            let export = try await a.portable(.export(haptics: true), deviceName: "A")
            guard case .archive(let file, let key) = export else {
                Issue.record("Missing archive"); return
            }
            let fresh = try await TrialEngines.persistent(
                signer: SoftwareTrialSigner(),
                journal: Storage(),
                authorizationPrompts: 2
            )
            let result = try await fresh.portable(.restore(file: file, key: key), deviceName: "C")
            guard case .recovered(let recovered) = result else {
                Issue.record("Missing archive data"); return
            }
            #expect(recovered.history.first?.extra == terms)
            #expect(recovered.history.first?.intent == list.records.first?.intent)
        }

        @Test(arguments: [false, true])
        func deferredCheckAndPaymentKeepTheirTermsAfterRestart(payment: Bool) async throws {
            let a = try await open(true)
            var b = try await open(false)
            let id = try await pair(a, b)
            var draft = PaymentDraft()
            draft.amount = "500.25"
            draft.currency = "GEL"
            draft.account = "ABCD1234"
            draft.beneficiary = "Ada"
            draft.purpose = "Rent"
            let terms: ApprovalTerms =
                payment ? .claimConfirmation(try await a.preview(draft)) : .contactCheck
            let packet = try await a.requestDeferred(payment ? draft : nil)
            let firstReview = try await b.review(capsule: packet)
            #expect(firstReview.freshness == .deferred)
            b.lock()
            b = try await open(false)
            let snapshot = try await b.perform(.select(id))
            let review = try #require(snapshot.selected?.review)
            #expect(review.terms == terms)
            #expect(review.expiresAt == firstReview.expiresAt)
            let reply = try await b.decide(review.operationID, decision: .decline)
            let outcome = try await a.accept(reply: reply)
            #expect(outcome.decision == .decline)
            #expect(
                outcome.facts.contains { fact in
                    if case .freshness(.deferred, .some) = fact.subject {
                        return fact.status == .needsAttention
                    }
                    return false
                }
            )
        }

        @Test func aLaterJournalReadCanInvalidateAnEarlierSelection() async throws {
            let a = try await open(true)
            let b = try await open(false)
            let id = try await pair(a, b)
            let packet = try await a.requestContactCheck()
            let sent = try await a.perform(.select(id))
            let request = try #require(sent.selected)
            _ = try await b.review(capsule: packet)
            let received = try await b.perform(.select(id))
            let incoming = try #require(received.selected)
            let operation = try #require(incoming.review?.operationID)
            let reply = try await b.decide(operation, decision: .approve)
            let saved = try await b.perform(.select(id))
            let answer = try #require(saved.selected)
            #expect(incoming.checked(against: saved.recoveryTasks).review == nil)
            #expect(answer.reply == reply)
            _ = try await a.accept(reply: reply)
            let completed = try await a.perform(.list)
            let closed = request.checked(against: completed.recoveryTasks)
            #expect(request.outgoing == packet)
            #expect(closed.outgoing == nil)
            #expect(!closed.pending)
            #expect(closed.contact == request.contact)
            let revoked = try await b.perform(.revoke(id))
            #expect(answer.checked(against: revoked.recoveryTasks).reply == nil)
            #expect(revoked.contacts.isEmpty && revoked.devices.map(\.blocked) == [true])
            #expect(try await b.perform(.remove(id)).devices.isEmpty)
        }

        @Test func pendingReviewAndResponseSurviveReopen() async throws {
            var a = try await open(true)
            var b = try await open(false)
            let id = try await pair(a, b)
            let packet = try await a.requestContactCheck()
            a.lock()
            #expect(first.closed.withLock { $0 })
            a = try await open(true)
            let resumed = try await a.perform(.select(id))
            #expect(resumed.selected?.outgoing == packet)
            #expect(resumed.recoveryTasks == [RecoveryTask(relationship: id, kind: .resendRequest)])
            _ = try await b.review(capsule: packet)
            b.lock()
            b = try await open(false)
            let review = try await b.perform(.select(id))
            #expect(review.recoveryTasks == [RecoveryTask(relationship: id, kind: .review)])
            let operation = try #require(review.selected?.review?.operationID)
            let reply = try await b.decide(operation, decision: .approve)
            b.lock()
            b = try await open(false)
            let committed = try await b.perform(.select(id))
            #expect(committed.selected?.reply == reply)
            #expect(committed.recoveryTasks == [RecoveryTask(relationship: id, kind: .resendReply)])
            let outcome = try await a.accept(reply: reply)
            #expect(outcome.decision == .approve)
            let log = try await a.perform(.list)
            #expect(log.records.first?.status == .approved)
            #expect(log.recoveryTasks.isEmpty)
            let cleared = try await a.perform(.clearHistory)
            #expect(cleared.records.isEmpty)
        }

        @Test(arguments: [20, 188])
        func radioAndFileKeepTheOriginalSignedPacket(limit: Int) async throws {
            let a = try await open(true)
            let b = try await open(false)
            _ = try await pair(a, b)
            let packet = try await a.requestContactCheck()
            let file = try TrialTransfer.file(packet, revocation: false)
            #expect(throws: (any Error).self) {
                try TrialTransfer.file(packet, revocation: true)
            }
            let key = try TrialRadio.key()
            let sealed = try TrialRadio.seal(file, key: key)
            var radio = TrialRadio()
            while !radio.complete {
                let frame = try TrialRadio.frame(sealed, offset: radio.partial.count, limit: limit)
                #expect(frame.count <= limit)
                try radio.append(frame)
            }
            #expect(throws: (any Error).self) { try radio.open(key: TrialRadio.key()) }
            let parsed = try TrialTransfer(file: radio.open(key: key))
            #expect(parsed.packet == packet)
            #expect(!parsed.revocation)
            _ = try await b.review(capsule: parsed.packet)
        }

    }

    extension JournalTests {
        @Test func linksNeedBothSignaturesAndSurviveReopen() async throws {
            let a = try await open(true)
            let b = try await open(false)
            let id = try await pair(a, b)
            let peers = try await b.perform(.list)
            let peer = try #require(peers.contacts.first)
            let result = try await b.portable(.proof(peer.id), deviceName: "B")
            guard case .proof(let proof) = result else { Issue.record("No proof"); return }
            await #expect(throws: TrialFailure.self) {
                try await a.portable(.admit(id, proof.dropLast()), deviceName: "A")
            }
            #expect(signer.steps.isEmpty)
            a.lock()
            let primary = try await open(true)
            let signed = try await primary.portable(.admit(id, proof), deviceName: "A")
            guard case .admission(let event) = signed else { Issue.record("No link"); return }
            let check = try await b.portable(.inspectDevice(event), deviceName: "B")
            guard case .linkPreview(let shown) = check else {
                Issue.record("Missing preview"); return
            }
            #expect(shown.event == event)
            _ = try await b.portable(.accept(event), deviceName: "B")
            b.lock()
            let reopened = try await open(false)
            let stored = try await reopened.portable(.links, deviceName: "B")
            guard case .links(let links) = stored else { Issue.record("No list"); return }
            #expect(links.count == 1)
            #expect(links.first?.event == event)
            let resultB = try await reopened.portable(.trustHistory, deviceName: "B")
            guard case .trustHistory(let entries) = resultB else {
                Issue.record("Missing history"); return
            }
            let entry = try #require(entries.first)
            #expect(entry.version == 2)
            #expect(entry.status == .current)
            #expect(!entry.canManage && entry.localSecondary)
            #expect(entry.events.first?.packet == event)
            try await restrictDevice(primary, reopened, entry)
            #expect(try await reopened.perform(.list).contacts.count == 1)
        }

        private func restrictDevice(
            _ a: any SavedTrialEngine,
            _ b: any SavedTrialEngine,
            _ link: TrustHistory
        ) async throws {
            let command = PortableAction.changeTrust(link.primaryID, link.secondaryID, .checks)
            #expect(command.signs)
            let signed = try await a.portable(command, deviceName: "A")
            guard case .signedTrust(let bytes) = signed else {
                Issue.record("Missing update"); return
            }
            let preview = try await b.portable(.inspectTrust(bytes), deviceName: "B")
            guard case .trustChange(let change) = preview else {
                Issue.record("Missing preview"); return
            }
            #expect(change.version == 3)
            #expect(change.events.last?.permission == .checks)
            let accepted = try await b.portable(.applyTrust(bytes), deviceName: "B")
            guard case .trustChange(let state) = accepted else {
                Issue.record("Missing state"); return
            }
            #expect(state.version == 3)
            #expect(state.events.last?.packet.isEmpty == true)
            #expect(state.status == .current)
        }

        @Test func replacementChecksOnlyTheOldPhonesRevocation() async throws {
            let a = try await open(true)
            let b = try await open(false)
            _ = try await pair(a, b)
            let saved = try await a.perform(.createRevocation)
            let event = try #require(saved.revocation)
            let otherFile = try await b.perform(.createRevocation)
            let otherEvent = try #require(otherFile.revocation)
            let archive = try await a.portable(.export(haptics: true), deviceName: "A")
            guard case .archive(let file, let key) = archive else {
                Issue.record("No archive"); return
            }
            let fresh = try await TrialEngines.persistent(
                signer: SoftwareTrialSigner(),
                journal: Storage(),
                authorizationPrompts: 2
            )
            let result = try await fresh.portable(.restore(file: file, key: key), deviceName: "C")
            guard case .recovered(let rows) = result else {
                Issue.record("No restored data"); return
            }
            let plan = try #require(rows.replacement)
            #expect(plan.sourceName == "A")
            #expect(plan.sourceID != plan.replacementID)
            #expect(plan.remainingIDs == rows.contacts.map(\.fingerprint))
            for input in [otherEvent, Data(event.dropLast()), event] {
                let command = PortableAction.checkLostDevice(input)
                #expect(!command.signs)
                let response = try await fresh.portable(command, deviceName: "C")
                guard case .checkedLostDevice(let valid) = response else {
                    Issue.record("No verification result"); return
                }
                #expect(valid == (input == event))
            }
            #expect(try await fresh.perform(.list).contacts.isEmpty)
        }

        @Test func archiveRestoresOnlyRecordsAndDoesNotTransferTrust() async throws {
            let a = try await open(true)
            let b = try await open(false)
            _ = try await pair(a, b)
            _ = try await a.requestContactCheck()
            _ = try await a.perform(.cancel)
            let result = try await a.portable(.export(haptics: false), deviceName: "A")
            guard case .archive(let file, let key) = result else {
                Issue.record("No archive"); return
            }
            try TrialTransfer.checkArchive(file)
            #expect(throws: (any Error).self) { try TrialTransfer.checkArchive(file.dropLast()) }
            let restore = PortableAction.restore(file: file, key: key)
            #expect(String(describing: result) == "PortableResult")
            #expect(String(reflecting: result) == "PortableResult")
            #expect(String(describing: restore) == "PortableAction")
            #expect(String(reflecting: restore) == "PortableAction")
            await #expect(throws: TrialFailure.self) {
                try await b.portable(restore, deviceName: "B")
            }
            let storage = Storage()
            let fresh = try SoftwareTrialSigner()
            let target = try await TrialEngines.persistent(
                signer: fresh,
                journal: storage,
                authorizationPrompts: 2
            )
            let imported = try await target.portable(restore, deviceName: "C")
            guard case .recovered(let rows) = imported else { Issue.record("No rows"); return }
            #expect(rows.contacts.first?.name == "B")
            #expect(rows.history.first?.status == .cancelled)
            #expect(rows.haptics == .disabled)
            let snapshot = try await target.perform(.list)
            #expect(snapshot.hasIdentity)
            #expect(snapshot.contacts.isEmpty)
            #expect(snapshot.records.isEmpty)
            target.lock()
            let reopened = try await TrialEngines.persistent(
                signer: fresh,
                journal: storage,
                authorizationPrompts: 2
            )
            let cleared = try await reopened.portable(.clear, deviceName: "C")
            guard case .recovered(let empty) = cleared else { Issue.record("No result"); return }
            #expect(empty.replacement == nil)
            #expect(empty.contacts.isEmpty && empty.history.isEmpty && empty.haptics == nil)
            #expect(try await reopened.perform(.list).hasIdentity)
        }

        @Test func cancelAndSignedRevocationSurviveReopen() async throws {
            var a = try await open(true)
            let b = try await open(false)
            #expect(try await !a.perform(.list).hasIdentity)
            let id = try await pair(a, b)
            let saved = try await a.perform(.list)
            let fingerprint = try #require(saved.contacts.first?.fingerprint)
            _ = try await a.requestContactCheck()
            let cancelled = try await a.perform(.cancel)
            #expect(cancelled.records.first?.status == .cancelled)
            let created = try await b.perform(.createRevocation)
            let event = try #require(created.revocation)
            let file = try TrialTransfer.file(event, revocation: true)
            let parsed = try TrialTransfer(file: file)
            #expect(parsed.revocation)
            let inspected = try await a.perform(.previewRevocation(parsed.packet))
            let preview = try #require(inspected.revocationPreview)
            #expect(preview.name == saved.contacts.first?.name)
            #expect(preview.fingerprint == fingerprint)
            #expect(inspected.contacts == saved.contacts)
            #expect(inspected.records.first?.status == .cancelled)
            _ = try await a.perform(.applyRevocation(preview))
            a.lock()
            #expect(first.closed.withLock { $0 })
            a = try await open(true)
            let list = try await a.perform(.list)
            #expect(list.contacts.isEmpty)
            #expect(list.hasIdentity)
            #expect(list.records.first?.status == .revoked)
            #expect(list.records.allSatisfy { $0.fingerprint == fingerprint })
            let own = try await a.perform(.createRevocation)
            #expect(own.revocation != nil)
            await #expect(throws: TrialFailure.self) { try await a.perform(.select(id)) }
        }

        @Test func printedRevocationCanBeCheckedOnAFreshPhone() async throws {
            let a = try await open(true)
            let b = try await open(false)
            _ = try await pair(a, b)
            let contacts = try await a.perform(.list)
            let created = try await b.perform(.createRevocation)
            let event = try #require(created.revocation)
            guard
                case .emergency(let bytes) = try await b.portable(
                    .emergencyCopy(event),
                    deviceName: "B"
                )
            else { Issue.record("Missing emergency copy"); return }
            b.lock()
            let parts = try TrialQr.parts(.emergency, bytes: bytes)
            let reader = try TrialQr.reader(.emergency)
            for _ in 1..<parts.total { _ = try reader.receive(parts.next()) }
            #expect(try reader.message() == nil)
            _ = try reader.receive(parts.next())
            let decoded = try #require(try reader.message())
            let checked = try EmergencyRecord(decoded)
            #expect(checked.event == event)
            #expect(checked.fingerprint == contacts.contacts.first?.fingerprint)
            #expect(throws: (any Error).self) { try EmergencyRecord(decoded.dropLast()) }
            #expect(try await a.perform(.list).contacts == contacts.contacts)
        }

        @Test func aCircleMemberCanForwardButCannotRevokeAnotherPhone() async throws {
            let a = try await open(true)
            let b = try await open(false)
            let c = try await TrialEngines.persistent(
                signer: SoftwareTrialSigner(),
                journal: Storage(),
                authorizationPrompts: 2
            )
            let peer = try await pair(a, b)
            _ = try await pair(a, c)
            _ = try await pair(b, c)
            let alice = try await a.perform(.list)
            let boris = try await b.perform(.list)
            let subject = try #require(alice.contacts.first { $0.id != peer })
            let other = try #require(boris.contacts.first { $0.id != peer })
            for id in [peer, subject.id] {
                _ = try await a.portable(.membership(id, true), deviceName: "A")
            }
            for id in [peer, other.id] {
                _ = try await b.portable(.membership(id, true), deviceName: "B")
            }
            let lost = try await c.perform(.createRevocation)
            let checked = try await b.perform(.previewRevocation(#require(lost.revocation)))
            _ = try await b.perform(.applyRevocation(#require(checked.revocationPreview)))
            let output = try await b.portable(.report(peer, other.id), deviceName: "B")
            guard case .report(let data) = output else { Issue.record("Missing update"); return }
            let preview = try await a.portable(.inspectReport(peer, data), deviceName: "A")
            guard case .inspected(let result) = preview else {
                Issue.record("Missing preview"); return
            }
            #expect(result.revocation)
            #expect(result.subject.id == subject.id)
            #expect(!result.subject.blocked)
            _ = try await a.portable(.applyReport(peer, subject.id, data), deviceName: "A")
            a.lock()
            let reopened = try await open(true)
            let list = try await reopened.perform(.list)
            #expect(list.contacts.map(\.id) == [peer])
        }
    }

    extension JournalTests {
        private func remote(_ first: Bool, _ action: RemoteCommand, _ bytes: Data = Data())
            async throws -> RemoteProgress
        {
            let engine = try await open(first)
            defer { engine.lock() }
            let result = try await engine.portable(
                .remote(action, bytes, "Signal", Data()),
                deviceName: first ? "A" : "B"
            )
            guard case .remote(let progress) = result else { throw TrialFailure.rejected }
            return progress
        }

        @Test func remoteContactRequiresBothReceiptsAcrossLocks() async throws {
            let offer = try await remote(true, .create)
            let reply = try await remote(false, .open, offer.packet)
            let first = try await remote(true, .open, reply.packet)
            #expect(first.code != reply.code)
            #expect(first.reference == reply.reference)
            let introA = try await remote(true, .compare, Data(reply.code.utf8))
            let introB = try await remote(false, .compare, Data(first.code.utf8))
            let a = try await remote(true, .open, introB.packet)
            let b = try await remote(false, .open, introA.packet)
            #expect(a.stage == "second")
            #expect(signer.steps.isEmpty)
            let signedA = try await remote(true, .sign, Data(b.code.utf8))
            let signedB = try await remote(false, .sign, Data(a.code.utf8))
            #expect(signedA.stage == "receipt")
            let saved = try await remote(true, .open, signedB.packet)
            #expect(saved.stage == "saved")
            _ = try await remote(false, .open, signedA.packet)
            let engine = try await open(true)
            let contacts = try await engine.perform(.list).contacts
            #expect(contacts.count == 1)
            #expect(contacts.first?.remote == "Signal")
            #expect(contacts.first?.verifiedAt != nil)
            #expect(signer.steps.count == 4)
        }

    }
#endif
