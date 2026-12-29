// SPDX-License-Identifier: MPL-2.0

import Foundation
public import Observation
public import PactCoreFFI
import PactHandover

/// The inbox presents one selected contact and its current operation.
///
/// "Paste" decides by the state, not by trial and error: with a request of
/// this device that waits, the text is the answer; else it is a request of
/// the contact. Each failure of the core closes its exchange. A saved
/// session reopens the journal, and the inbox selects the same contact again.
/// Without a journal, the inbox then shows the "no contact" sentence under the
/// message. While a call of the core runs, a new action that needs the core
/// does nothing.
@Observable
public final class InboxModel {
    /// True when the session has a paired contact.
    public private(set) var hasContact = false
    /// The open request of the contact.
    public private(set) var incoming: ApprovalReview?
    /// True when the request of this device waits for an answer.
    public private(set) var outgoing = false
    private(set) var outgoingIntent = ApprovalIntent.contactCheck
    /// What the waiting request asked, while the retention rules still allow the terms.
    private(set) var outgoingTerms: ApprovalTerms?
    /// `nil` when nobody waits, or when the journal does not tell which window the request has.
    private(set) var outgoingDeadline: SentDeadline?
    /// The deadline of the request that the answer of this process is for.
    private(set) var answerDeadline: SentDeadline?
    /// True when the answer of this device is ready to send again.
    public private(set) var answer = false
    /// The message above the rows.
    public internal(set) var message: InboxMessage?
    /// The current screen.
    public private(set) var route = InboxRoute.inbox
    /// The flow of the open review.
    public private(set) var flow: DecisionFlowModel?
    /// The result of the last answer of the contact.
    public private(set) var outcome: ApprovalOutcome?
    /// The open pairing flow.
    public private(set) var pairing: PairingModel?

    @ObservationIgnored let session: any RequestSession
    @ObservationIgnored private let carrier: CarrierExplanation
    @ObservationIgnored private let pairingSession: (any PairingSession)?
    #if DEBUG
        /// True while a form of the user is open. A received file must not close it.
        @ObservationIgnored var drafting = false
        @ObservationIgnored var onSessionLost: (() -> Void)?
        @ObservationIgnored var onDecisionSaved: (() -> Void)?
        @ObservationIgnored var onNewRequest: (() -> Void)?
        @ObservationIgnored var onOutgoing: ((Data, Data) -> Void)?
    #endif
    private var busy = false
    /// True while this device signs a new request.
    private(set) var preparing = false
    @ObservationIgnored private(set) var generation = 0
    @ObservationIgnored private var outgoingCapsule: Data?
    @ObservationIgnored private var answerCapsule: Data?
    @ObservationIgnored private var incomingCapsule: Data?
    @ObservationIgnored private var incomingOpen = false

    /// Creates the inbox of `session`. Without `pairing`, the inbox has no
    /// pairing action.
    public init(
        session: any RequestSession,
        pairing: (any PairingSession)? = nil,
        carrier: CarrierExplanation = .process
    ) {
        self.session = session
        self.pairingSession = pairing
        self.carrier = carrier
    }

    private(set) var selectedContact: SavedContact?
    @ObservationIgnored private var retired = false
    private(set) var journalChanged = false

    var canSwitch: Bool {
        guard !busy, pairing == nil else { return false }
        switch route {
        case .inbox, .send: return true
        case .review, .result: return false
        }
    }

    func restore(
        _ selection: ResumedContact,
        records: [JournalRecord],
        sent: ApprovalFreshness? = nil
    ) {
        selectedContact = selection.contact
        hasContact = true
        outgoingCapsule = selection.outgoing
        outgoing = selection.pending
        incoming = selection.review
        incomingOpen = incoming != nil
        answerCapsule = selection.reply
        answer = selection.reply != nil
        let record = records.first {
            $0.relationship == selection.contact.id && !$0.incoming && $0.status == .pending
        }
        outgoingIntent = record?.intent ?? .contactCheck
        outgoingDeadline = record.flatMap { SentDeadline(restored: $0, known: sent) }
        outgoingTerms = record?.payment.map(ApprovalTerms.claimConfirmation) ?? record?.extra
    }

    var payments: (any PaymentSession)? { session as? any PaymentSession }

    /// True when the inbox shows "Pair with a contact".
    public var canPair: Bool { pairingSession != nil && !hasContact }

    /// Opens the pairing flow. It does nothing while the session has a
    /// contact, while another screen is open, or while a call runs: the
    /// pairing starts a new exchange of the core.
    public func startPairing() {
        message = nil
        guard let pairingSession, !hasContact, route == .inbox, pairing == nil, !busy else {
            return
        }
        let name = DeviceNameDraft(normalize: pairingSession.normalizedDeviceName)
        pairing = PairingModel(session: pairingSession, deviceName: name) { [weak self] in
            self?.finishPairing()
        }
    }

    /// True while the full carrier explanation must come before a send.
    public var carrierExplanationPending: Bool { carrier.isPending }

    /// True when "Review again" can open the kept request.
    public var reviewable: Bool { incoming != nil }

    /// True when the inbox shows "End session".
    public var hasSessionState: Bool { hasContact || incoming != nil || outgoing || answer }

    /// Reads whether the session has a contact.
    public func refresh() async {
        await exclusive { await self.sync(leaveRoute: true) }
    }

    /// Reads a pasted text. With a request of this device that waits, it is
    /// the answer; else it is a request of the contact.
    public func paste(_ text: String?) async {
        message = nil
        guard let capsule = text.flatMap(CapsuleText.decode) else {
            return message = .nothingUsable
        }
        await verify(capsule)
    }

    /// Binary files do not have the size limit of base64 text.
    func verify(_ capsule: Data) async {
        message = nil
        await exclusive {
            let start = self.generation
            do throws(RequestFailure) {
                if self.outgoing {
                    let result = try await self.session.accept(reply: capsule)
                    guard start == self.generation else { return }
                    if result.decision != nil {
                        Self.erase(&self.outgoingCapsule)
                        self.outgoing = false
                    }
                    self.journalChanged = true
                    self.outcome = result
                    self.route = .result
                } else {
                    let review = try await self.session.review(capsule: capsule)
                    guard start == self.generation else { return }
                    self.startReview(review, capsule: capsule)
                    #if DEBUG
                        self.onNewRequest?()
                    #endif
                }
            } catch {
                guard start == self.generation else { return }
                await self.fail(error.reason, .couldNotOpen)
            }
        }
    }

    /// Opens the request of the contact: the same review while it is
    /// open, else a new review of the kept request.
    public func openIncoming() async {
        message = nil
        guard route == .inbox else { return }
        expireIncomingIfNeeded(at: .now)
        guard let incoming else { return }
        if incomingOpen {
            openReview(incoming)
        } else {
            await reviewAgain()
        }
    }

    /// Opens a new review of the kept request after a failure.
    public func reviewAgain() async {
        message = nil
        if incomingOpen, let incoming { return openReview(incoming) }
        guard let capsule = incomingCapsule else {
            await reviewSaved()
            return
        }
        await exclusive {
            let start = self.generation
            do throws(RequestFailure) {
                let review = try await self.session.review(capsule: capsule)
                guard start == self.generation else { return }
                self.startReview(review, capsule: capsule)
            } catch {
                guard start == self.generation else { return }
                await self.fail(error.reason, .couldNotOpen)
            }
        }
    }

    /// Opens the send screen of a kept message.
    public func send(_ kind: SendKind) {
        message = nil
        guard canResend(kind) else { return }
        route = .send(kind)
    }

    /// The text of a kept message, or `nil`.
    public func textToSend(_ kind: SendKind) -> String? {
        packetToSend(kind).map(CapsuleText.encode)
    }

    func canResend(_ kind: SendKind) -> Bool {
        packetToSend(kind) != nil
    }

    private func packetToSend(_ kind: SendKind) -> Data? {
        kind == .request ? outgoingCapsule : answerCapsule
    }

    /// Records the first send of this process.
    public func markCarrierExplained() {
        carrier.markExplained()
    }

    /// Removes the message.
    public func dismissMessage() {
        message = nil
    }

    /// Goes back to the inbox. A review stays open while a prompt runs.
    public func back() {
        switch route {
        case .inbox:
            break
        case .review:
            if case .authorizing = flow?.state { return }
            if flow?.state == .committing { return }
            if flow?.state == .failed(.expired) { discardExpiredRequest() }
            closeReview()
        case .result:
            outcome = nil
            route = .inbox
        case .send:
            route = .inbox
        }
    }

    /// Ends the session: an open prompt is cancelled, the session forgets
    /// the contact, and the inbox drops each request.
    public func lock() {
        closePairing()
        session.lock()
        clear()
        route = .inbox
        flow = nil
        outcome = nil
        message = nil
    }

    private func finishPairing() {
        closePairing()
        Task { await refresh() }
    }

    private func closePairing() {
        pairing?.dispose()
        pairing = nil
    }

    func exclusive(_ body: () async -> Void) async {
        guard !busy, !retired else { return }
        busy = true
        defer { busy = false }
        await body()
    }

    private func sync(leaveRoute: Bool) async {
        let start = generation
        let contact = await session.hasContact()
        guard start == generation else { return }
        if contact {
            hasContact = true
        } else if await reselect() {
            return
        } else {
            guard start == generation else { return }
            clear()
            if leaveRoute {
                route = .inbox
                flow = nil
            }
        }
    }

    /// `kept` tells what failed when the session is still open. The general texts of `reason` ask
    /// for a new unlock.
    func fail(_ reason: ApprovalError?, _ kept: InboxMessage) async {
        closeReview()
        await sync(leaveRoute: true)
        switch reason {
        case nil: message = kept
        case .internalFailure where hasContact, .unavailable where hasContact: message = kept
        case let reason?: message = .failed(reason)
        }
    }

    private func startReview(_ review: ApprovalReview, capsule: Data) {
        Self.erase(&incomingCapsule)
        journalChanged = true
        incomingCapsule = capsule
        Self.erase(&answerCapsule)
        answer = false
        incomingOpen = true
        hasContact = true
        incoming = review
        message = nil
        openReview(review)
    }

    func openReview(_ review: ApprovalReview) {
        let start = generation
        let service = InboxApprovalService(
            session: session,
            onSigned: { [weak self] answer in self?.signed(answer, generation: start) },
            onFailed: { [weak self] in await self?.decisionFailed($0, generation: start) }
        )
        flow = DecisionFlowModel(review: review, service: service)
        route = .review
    }
}

extension InboxModel {
    func closeReview() {
        flow = nil
        route = .inbox
    }

    private func signed(_ capsule: Data, generation start: Int) {
        guard start == generation else { return }
        Self.erase(&answerCapsule)
        journalChanged = true
        #if DEBUG
            onDecisionSaved?()
        #endif
        answerCapsule = capsule
        answerDeadline = incoming.map(SentDeadline.init)
        discardIncoming()
        answer = true
    }

    private func decisionFailed(_ error: ApprovalError, generation start: Int) async {
        guard start == generation else { return }
        incomingOpen = false
        if error == .outcomeUnknown { discardIncoming() }
        await sync(leaveRoute: false)
    }

    private func discardIncoming() {
        Self.erase(&incomingCapsule)
        incomingOpen = false
        incoming = nil
    }

    private func clear() {
        #if DEBUG
            if hasContact && !retired { onSessionLost?() }
        #endif
        generation += 1
        Self.erase(&outgoingCapsule)
        Self.erase(&answerCapsule)
        discardIncoming()
        hasContact = false
        selectedContact = nil
        outgoing = false
        outgoingTerms = nil
        outgoingDeadline = nil
        answerDeadline = nil
        answer = false
    }

    /// Overwrites the bytes of a kept capsule before the model drops it.
    private static func erase(_ capsule: inout Data?) {
        guard var bytes = capsule else { return }
        capsule = nil
        bytes.resetBytes(in: 0..<bytes.count)
    }
}

extension InboxModel {
    /// An inbox timer cannot interrupt a review, a prompt or a commit.
    func expireIncomingIfNeeded(at now: Date) {
        guard route == .inbox, let incoming, incoming.expiresAt <= now else { return }
        discardExpiredRequest()
    }

    func discardExpiredRequest() {
        discardIncoming()
        journalChanged = true
        message = .expired
    }

    /// A delayed action of the old screen cannot use a later selection of the same engine.
    func retire() {
        retired = true
        clear()
        route = .inbox
        flow = nil
        outcome = nil
        message = nil
    }

    /// The core checks the live deadline and the exact bytes before each handoff.
    func delivery(_ kind: SendKind) async -> Data? {
        guard route == .send(kind), !busy, let original = packetToSend(kind) else { return nil }
        guard let contact = selectedContact else { return original }
        guard let journal = session as? any JournalSession else { return nil }
        let start = generation
        busy = true
        defer { busy = false }
        do {
            let snapshot = try await journal.perform(.select(contact.id), reason: "")
            guard start == generation, route == .send(kind),
                let value = snapshot.selected, value.contact.id == contact.id
            else { return nil }
            let packet = kind == .request ? value.outgoing : value.reply
            guard packet == original else {
                journalChanged = true
                restore(value, records: snapshot.records, sent: outgoingDeadline?.freshness)
                route = .inbox
                message = .expired
                return nil
            }
            return original
        } catch {
            guard start == generation else { return nil }
            await fail(error as? ApprovalError, .couldNotOpen)
            return nil
        }
    }
}

extension InboxModel {
    func sendRequest(
        terms: ApprovalTerms,
        freshness: ApprovalFreshness = .interactive,
        _ make: () async throws(RequestFailure) -> Data
    ) async {
        message = nil
        guard hasContact, !outgoing, incoming == nil else { return }
        await exclusive {
            self.preparing = true
            defer { self.preparing = false }
            let created = Date.now
            let start = self.generation
            do throws(RequestFailure) {
                let capsule = try await make()
                guard start == self.generation else { return }
                Self.erase(&self.answerCapsule)
                self.answer = false
                self.outgoingCapsule = capsule
                self.outgoing = true
                self.journalChanged = true
                self.outgoingIntent = terms.intent
                self.outgoingTerms = terms
                self.outgoingDeadline = SentDeadline(created: created, freshness: freshness)
                self.route = .send(.request)
                #if DEBUG
                    if let contact = self.selectedContact {
                        self.onOutgoing?(contact.id, capsule)
                    }
                #endif
            } catch {
                guard start == self.generation else { return }
                await self.fail(error.reason, .requestFailed)
            }
        }
    }
}
