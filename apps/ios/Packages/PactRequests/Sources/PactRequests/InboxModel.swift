// SPDX-License-Identifier: MPL-2.0

import Foundation
public import Observation
public import PactCoreFFI
import Synchronization

/// A message above the rows of the inbox.
public nonisolated enum InboxMessage: Sendable, Equatable {
    /// The pasted text is not a Pact request or answer.
    case nothingUsable
    /// The session could not open the pasted message, and it ended.
    case couldNotOpen
    /// The session could not make the request, and it ended.
    case requestFailed
    /// The session returned a specific failure.
    case failed(ApprovalError)
    /// The live request or answer is no longer available.
    case expired
}

/// What the send screen sends.
public nonisolated enum SendKind: Sendable, Hashable {
    /// The request of this device.
    case request
    /// The answer of this device to the request of the contact.
    case answer
}

/// The screen of the requests area. The model keeps the data of each
/// screen, so no capsule goes into a navigation path or saved state.
public nonisolated enum InboxRoute: Sendable, Hashable {
    case inbox
    case review
    case result
    case send(SendKind)
}

/// The first send of each process shows the full carrier explanation
/// (docs/DESIGN.md §5.5). The mark is in memory only, and it survives the
/// end of a session.
public nonisolated final class CarrierExplanation: Sendable {
    /// The mark of this process.
    public static let process = CarrierExplanation()

    private let explained = Atomic(false)

    /// Creates an unmarked explanation. Tests use it.
    public init() {}

    /// True until the first send.
    public var isPending: Bool { !explained.load(ordering: .acquiring) }

    /// Records the first send.
    public func markExplained() {
        explained.store(true, ordering: .releasing)
    }
}

/// The inbox presents one selected contact and its current operation.
///
/// "Paste" decides by the state, not by trial and error: with a request of
/// this device that waits, the text is the answer; else it is a request of
/// the contact. Each failure of the core ends the session, so the inbox
/// then shows the "no contact" sentence under the message. While a call of
/// the core runs, a new action that needs the core does nothing.
@Observable
public final class InboxModel {
    /// True when the session has a paired contact.
    public private(set) var hasContact = false
    /// The open request of the contact.
    public private(set) var incoming: ApprovalReview?
    /// True when the request of this device waits for an answer.
    public private(set) var outgoing = false
    private(set) var outgoingIntent = ApprovalIntent.contactCheck
    /// True when the answer of this device is ready to send again.
    public private(set) var answer = false
    /// The message above the rows.
    public private(set) var message: InboxMessage?
    /// The current screen.
    public private(set) var route = InboxRoute.inbox
    /// The flow of the open review.
    public private(set) var flow: DecisionFlowModel?
    /// The result of the last answer of the contact.
    public private(set) var outcome: ApprovalOutcome?
    /// The open pairing flow.
    public private(set) var pairing: PairingModel?

    @ObservationIgnored private let session: any RequestSession
    @ObservationIgnored private let carrier: CarrierExplanation
    @ObservationIgnored private let pairingSession: (any PairingSession)?
    #if DEBUG
        @ObservationIgnored var onDecisionSaved: (() -> Void)?
        @ObservationIgnored var onNewRequest: (() -> Void)?
        @ObservationIgnored var onOutgoing: ((Data, Data) -> Void)?
    #endif
    private var busy = false
    @ObservationIgnored private var generation = 0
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

    func restore(_ selection: ResumedContact, records: [JournalRecord]) {
        selectedContact = selection.contact
        hasContact = true
        outgoingCapsule = selection.outgoing
        outgoing = selection.outgoing != nil
        incoming = selection.review
        incomingOpen = incoming != nil
        answerCapsule = selection.reply
        answer = selection.reply != nil
        outgoingIntent =
            records.first { $0.relationship == selection.contact.id && $0.status == .pending }?
            .intent ?? .contactCheck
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
        pairing = PairingModel(session: pairingSession) { [weak self] in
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
        guard let text, let capsule = CapsuleText.decode(text) else {
            message = .nothingUsable
            return
        }
        await verify(capsule)
    }

    /// Binary files do not have the size limit of base64 text.
    func verify(_ capsule: Data) async {
        message = nil
        await exclusive {
            let start = self.generation
            do throws(RequestFailure) {
                if self.outgoingCapsule != nil {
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
                await self.fail(error.reason.map(InboxMessage.failed) ?? .couldNotOpen)
            }
        }
    }

    /// Opens the request of the contact: the same review while it is
    /// open, else a new review of the kept request.
    public func openIncoming() async {
        message = nil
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
        guard let capsule = incomingCapsule else {
            closeReview()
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
                await self.fail(error.reason.map(InboxMessage.failed) ?? .couldNotOpen)
            }
        }
    }

    /// Opens the send screen of a kept message.
    public func send(_ kind: SendKind) {
        message = nil
        guard textToSend(kind) != nil else { return }
        route = .send(kind)
    }

    /// The text of a kept message, or `nil`.
    public func textToSend(_ kind: SendKind) -> String? {
        packetToSend(kind).map(CapsuleText.encode)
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

    private func exclusive(_ body: () async -> Void) async {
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
        } else {
            clear()
            if leaveRoute {
                route = .inbox
                flow = nil
            }
        }
    }

    private func fail(_ failure: InboxMessage) async {
        closeReview()
        await sync(leaveRoute: true)
        message = failure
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

    private func openReview(_ review: ApprovalReview) {
        let start = generation
        let service = InboxApprovalService(
            session: session,
            onSigned: { [weak self] answer in self?.signed(answer, generation: start) },
            onFailed: { [weak self] in await self?.decisionFailed(generation: start) }
        )
        flow = DecisionFlowModel(review: review, service: service)
        route = .review
    }

    private func closeReview() {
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
        Self.erase(&incomingCapsule)
        incomingOpen = false
        incoming = nil
        answer = true
    }

    private func decisionFailed(generation start: Int) async {
        guard start == generation else { return }
        incomingOpen = false
        await sync(leaveRoute: false)
    }

    private func clear() {
        generation += 1
        Self.erase(&outgoingCapsule)
        Self.erase(&answerCapsule)
        Self.erase(&incomingCapsule)
        incomingOpen = false
        hasContact = false
        selectedContact = nil
        incoming = nil
        outgoing = false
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
                restore(value, records: snapshot.records)
                route = .inbox
                message = .expired
                return nil
            }
            return original
        } catch {
            guard start == generation else { return nil }
            lock()
            message = (error as? ApprovalError).map(InboxMessage.failed) ?? .couldNotOpen
            return nil
        }
    }

}

extension InboxModel {
    /// Makes a contact check and opens the send screen.
    public func sendContactCheck() async {
        await sendRequest(intent: .contactCheck) { () throws(RequestFailure) in
            try await self.session.request()
        }
    }

    func sendPayment(_ draft: PaymentDraft, with payments: any PaymentSession) async {
        await sendRequest(intent: .claimConfirmation) { () throws(RequestFailure) in
            try await payments.requestPayment(draft)
        }
    }

    #if DEBUG
        func sendDeferred(_ payment: PaymentDraft? = nil) async {
            guard let payments, selectedContact != nil else { return }
            let intent: ApprovalIntent = payment == nil ? .contactCheck : .claimConfirmation
            await sendRequest(intent: intent) { () throws(RequestFailure) in
                try await payments.requestDeferred(payment)
            }
        }

        func sendAction(_ terms: ApprovalTerms, with journal: any JournalSession) async {
            await sendRequest(intent: terms.intent) { () throws(RequestFailure) in
                try await journal.requestAction(terms)
            }
        }
    #endif

    private func sendRequest(
        intent: ApprovalIntent,
        _ make: () async throws(RequestFailure) -> Data
    ) async {
        message = nil
        guard hasContact, outgoingCapsule == nil, incoming == nil else { return }
        await exclusive {
            let start = self.generation
            do throws(RequestFailure) {
                let capsule = try await make()
                guard start == self.generation else { return }
                Self.erase(&self.answerCapsule)
                self.answer = false
                self.outgoingCapsule = capsule
                self.outgoing = true
                self.journalChanged = true
                self.outgoingIntent = intent
                self.route = .send(.request)
                #if DEBUG
                    if let contact = self.selectedContact {
                        self.onOutgoing?(contact.id, capsule)
                    }
                #endif
            } catch {
                guard start == self.generation else { return }
                await self.fail(error.reason.map(InboxMessage.failed) ?? .requestFailed)
            }
        }
    }
}
