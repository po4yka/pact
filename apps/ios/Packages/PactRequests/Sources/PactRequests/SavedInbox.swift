// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import Observation
public import PactCoreFFI
import PactHandover

/// A durable service. Both the saved inbox and the pairing use this session.
public protocol JournalSession: PairingSession, PaymentSession {
    /// Opens the device journal with user presence.
    func unlock(reason: String) async throws
    #if DEBUG
        /// Checks the exact action or resolves the selected device.
        func previewAction(_ draft: ActionDraft) async throws(RequestFailure) -> ApprovalTerms
        /// Signs the action that the user reviewed.
        func requestAction(_ terms: ApprovalTerms) async throws(RequestFailure) -> Data
        /// Signs a request of a type with its own draft.
        func requestTerms(_ draft: ActionDraft, deferred: Bool) async throws(RequestFailure) -> Data
        /// Runs a device or archive operation while the journal is open.
        /// `deviceName` is for an action that makes the first card of this device.
        func portable(_ action: PortableAction, deviceName: String?, reason: String) async throws
            -> PortableResult
    #endif
    /// Serializes a typed command with the other operations of this session.
    func perform(_ action: JournalAction, reason: String) async throws -> JournalSnapshot
    /// The exact bytes that the selected contact can still receive, or nothing.
    func handoff() async throws -> Data?
}

/// Keeps only a view of the committed journal. A lock invalidates late calls.
@Observable
public final class SavedInbox {
    @ObservationIgnored let session: any JournalSession
    @ObservationIgnored private var generation = 0
    private(set) var snapshot: JournalSnapshot?
    /// The signed revocation of this phone. The snapshot has it only until the next action of the
    /// journal, thus the model keeps it until the lock.
    private(set) var ownRevocation: Data?
    private(set) var inbox: InboxModel?
    private(set) var pairing: PairingModel?
    private(set) var busy = false
    /// The name of this device until its first card exists.
    private(set) var deviceName: DeviceNameDraft
    /// The contact that the last pairing added, until the next operation.
    private(set) var newContact: Data?
    @ObservationIgnored private var arrivalShown = false
    /// The last packet that this unlocked session sent to each contact, with its reply window. A
    /// later request to the contact has another packet, so it never gets this window.
    @ObservationIgnored private var sent: [Data: (packet: Data, freshness: ApprovalFreshness)] = [:]
    private(set) var checkHistoryAfterUnlock = false

    private(set) var historyRef: Data?

    func lockForHistory(_ reference: Data? = nil) {
        lock()
        historyRef = reference
        checkHistoryAfterUnlock = true
    }
    private(set) var failure: LocalizedStringResource?
    /// Why a check of the biometric key or a prompt stopped the last portable action.
    private(set) var authorizationFailure: LocalizedStringResource?

    #if DEBUG
        let badge = PendingBadge()
        /// A second file arrived while the first one waits. The first file ends this state.
        var fileWaiting = false
        private(set) var trust = ContactTrust.empty
        /// True while the recovery key of a new archive is on the screen.
        var archiveKeyPending = false
        var invitation: Data? { didSet { if invitation == nil { fileWaiting = false } } }
        var pending: TrialTransfer? {
            didSet {
                senderMatch = nil
                if pending == nil { fileWaiting = false }
            }
        }
        /// The file of the share extension, and its bytes while they are in `pending`.
        @ObservationIgnored var sharedFile: URL?
        @ObservationIgnored var sharedBytes: Data?
        /// The result of the route lookup for the waiting capsule.
        var senderMatch: SenderMatch?
        var invalidFile = false
        var readingFile = false
        var transferGeneration: Int { generation }

        func previewAction(_ draft: ActionDraft, in model: InboxModel) async -> ApprovalTerms? {
            guard inbox === model else { return nil }
            failure = nil
            do {
                return try await session.previewAction(draft)
            } catch {
                guard inbox === model else { return nil }
                if case .device = draft {} else if error.reason == nil { return nil }
                let reason = error.reason ?? .unavailable
                await recover(from: reason, reason.journalMessage)
                return nil
            }
        }

        /// Read-only operations keep the selected inbox, also after a failure.
        func readOperation(_ action: PortableAction) async -> PortableResult? {
            guard snapshot != nil else { return nil }
            let start = generation
            do {
                let result = try await session.portable(
                    action,
                    deviceName: nil,
                    reason: ""
                )
                return start == generation ? result : nil
            } catch {
                guard start == generation else { return nil }
                await recover(
                    from: error,
                    (error as? ApprovalError ?? .internalFailure).journalMessage
                )
                return nil
            }
        }

        func portable(_ action: PortableAction, reason: String = "") async -> PortableResult? {
            authorizationFailure = nil
            guard let current = snapshot, canSwitch else { return nil }
            let name = current.hasIdentity ? nil : try? deviceName.checked.get()
            let start = generation
            busy = true
            newContact = nil
            failure = nil
            defer { if generation == start { busy = false } }
            inbox?.retire()
            inbox = nil
            do {
                let result = try await session.portable(
                    action,
                    deviceName: name,
                    reason: reason
                )
                guard generation == start else { return nil }
                switch action {
                case .changeTrust, .accept, .admit, .applyTrust, .rotateDevice, .restore,
                    .introduceContact, .advanceIntroduction, .cancelIntroduction, .applyReport,
                    .remote,
                    .startRotation,
                    .advanceRotation:
                    let refreshed = try await session.perform(.list, reason: "")
                    guard generation == start else { return nil }
                    let nextTrust =
                        refreshed.hasIdentity ? try await ContactTrust.read(session) : .empty
                    guard generation == start else { return nil }
                    trust = nextTrust
                    snapshot = refreshed
                    badge.refresh(self)
                    CloudAlerts.reconcile(contacts: refreshed.contacts)
                default: break
                }
                return result
            } catch {
                guard generation == start else { return nil }
                if let stopped = error as? ApprovalError,
                    [
                        .biometricKeyEnded, .cancelled, .authenticationFailed, .lockedOut,
                        .timedOut, .authorizationUnavailable,
                    ].contains(stopped)
                {
                    authorizationFailure = stopped.journalMessage
                }
                await recover(from: error, action.failureMessage(for: error))
                return nil
            }
        }
    #endif

    /// A failure closes the exchange of the core, and the session reopens the journal. Keeps the
    /// directory or the selected inbox on screen when that works, so that the user stays in the
    /// task. An unknown outcome always locks, because only a fresh unlock can show what was saved.
    private func recover(from error: any Error, _ message: LocalizedStringResource) async {
        let start = generation
        guard snapshot != nil else { return }
        var open = false
        if error as? ApprovalError != .outcomeUnknown {
            if let inbox {
                open = await inbox.recoverSelection()
            } else if let next = try? await session.perform(.list, reason: ""),
                start == generation
            {
                open = (try? await loadPolicy(next, after: .list)) != nil
            }
        }
        guard start == generation else { return }
        if !open { close() }
        failure = message
    }

    /// Creates a locked directory.
    public init(session: any JournalSession) {
        self.session = session
        deviceName = DeviceNameDraft(normalize: session.normalizedDeviceName)
    }

    /// Stops prompts and removes every visible value from memory.
    public func lock(_ reason: LockReason? = nil) {
        let loss = lossNotice ?? (snapshot == nil ? nil : reason?.text)
        close()
        deviceName = DeviceNameDraft(normalize: session.normalizedDeviceName)
        failure = loss
    }

    /// What the user loses with a lock. A second lock keeps the text of the first one.
    private var lossNotice: LocalizedStringResource? {
        #if DEBUG
            if archiveKeyPending {
                return requestsText(
                    "Pact locked before you confirmed the recovery key. If you did not store the key, nobody can open the saved archive. Create a new archive."
                )
            }
        #endif
        if pairing?.pauses == true {
            return requestsText(
                "The pairing is paused. Unlock Pact and open the pairing again to continue from the same step."
            )
        }
        return snapshot == nil ? failure : nil
    }

    /// Locks after a failed operation. The typed name of this device stays for the next attempt,
    /// because the first card keeps its name for good.
    private func close() {
        generation += 1
        historyRef = nil
        checkHistoryAfterUnlock = false
        #if DEBUG
            badge.stop()
            archiveKeyPending = false
            trust = .empty
            invitation = nil
            pending = sharedBytes == nil ? nil : pending
            invalidFile = false
            readingFile = false
        #endif
        pairing?.dispose()
        pairing = nil
        inbox?.retire()
        session.lock()
        inbox = nil
        snapshot = nil
        ownRevocation = nil
        newContact = nil
        sent = [:]
        failure = nil
        busy = false
    }

    /// False when an action would make the first card of this device with a name that the core does
    /// not accept. The field of the name then takes the focus.
    func acceptsDeviceName() -> Bool {
        guard let snapshot else { return false }
        return snapshot.hasIdentity || deviceName.submit() != nil
    }

    var canSwitch: Bool {
        !busy && pairing == nil && (inbox?.canSwitch ?? true)
    }

    /// Returns true only when the session completed `action` and the directory shows its result.
    @discardableResult
    func update(_ action: JournalAction) async -> Bool {
        guard canSwitch else { return false }
        let start = generation
        busy = true
        newContact = nil
        failure = nil
        defer { if generation == start { busy = false } }
        do {
            if inbox?.hasContact == false {
                lock()
                return false
            }
            inbox?.retire()
            inbox = nil
            if snapshot == nil {
                guard case .list = action else { return false }
                try await session.unlock(
                    reason: ApprovalPromptReason.openJournal
                )
                guard start == generation else { return false }
            }
            let next = try await session.perform(
                action,
                reason: String(localized: requestsText("Create a revocation for this device"))
            )
            guard start == generation else { return false }
            try await loadPolicy(next, after: action)
            return start == generation
        } catch {
            guard start == generation else { return false }
            if snapshot != nil {
                let message = (error as? ApprovalError ?? .internalFailure).journalMessage
                await recover(from: error, message)
                return false
            }
            let retryHistory = checkHistoryAfterUnlock
            let retryRef = historyRef
            close()
            historyRef = retryRef
            checkHistoryAfterUnlock = retryHistory
            failure = (error as? ApprovalError ?? .internalFailure).journalMessage
            return false
        }
    }

    private func loadPolicy(_ next: JournalSnapshot, after action: JournalAction) async throws {
        #if DEBUG
            let start = generation
            if next.hasIdentity, next.selected == nil {
                let nextTrust = try await ContactTrust.read(session)
                guard generation == start else { return }
                trust = nextTrust
            }
        #endif
        apply(next, after: action)
    }

    private func apply(_ next: JournalSnapshot, after action: JournalAction) {
        snapshot = next
        ownRevocation = next.revocation ?? ownRevocation
        historyRef = nil
        checkHistoryAfterUnlock = false
        #if DEBUG
            badge.refresh(self)
            CloudAlerts.reconcile(contacts: next.contacts)
        #endif
        if let selection = next.selected {
            let model = InboxModel(session: session)
            #if DEBUG
                model.onSessionLost = { [weak self] in self?.badge.stop() }
                model.onNewRequest = { [weak self] in
                    RequestNotifications.deliver()
                    if let self { badge.refresh(self) }
                }
                model.onDecisionSaved = { [weak self] in
                    if let self { badge.refresh(self) }
                }
                model.onOutgoing = { [weak self, weak model] id, packet in
                    guard let self else { return }
                    sent[id] = model?.outgoingDeadline.map { (packet, $0.freshness) }
                    CloudAlerts.notifyIfEnabled(relationshipId: id, packet: packet, directory: self)
                }
            #endif
            let window = sent[selection.contact.id].flatMap {
                $0.packet == selection.outgoing ? $0.freshness : nil
            }
            model.restore(selection, records: next.records, sent: window)
            inbox = model
        } else if case .pair = action {
            let name = next.hasIdentity ? nil : deviceName
            pairing = PairingModel(
                session: session,
                contacts: next.contacts,
                deviceName: name
            ) { [weak self] in
                self?.finishPairing()
            }
        }
    }
}

extension SavedInbox {
    private func finishPairing() {
        guard let flow = pairing else { return }
        flow.dispose()
        pairing = nil
        if case .stopped = flow.step {
            lock()
            failure = requestsText("Pairing stopped. Unlock contacts to continue.")
        } else if flow.began {
            let start = generation
            let added = flow.added
            Task {
                guard generation == start else { return }
                await update(.list)
                guard generation == start, let added else { return }
                markNewContact(added)
            }
        }
    }

    private func markNewContact(_ id: Data) {
        guard snapshot?.contacts.contains(where: { $0.id == id }) == true else { return }
        arrivalShown = false
        newContact = id
    }
}

extension SavedInbox {
    /// Why Pact locked without a request of the user.
    public enum LockReason: Sendable {
        /// The user took a screenshot.
        case screenshot
        /// The background stay reached the limit.
        case background
        /// The system recorded or shared the screen.
        case capture

        var text: LocalizedStringResource {
            switch self {
            case .screenshot: requestsText("Pact locked because you took a screenshot.")
            case .background:
                requestsText("Pact locked because it was in the background for 5 minutes or more.")
            case .capture: requestsText("Pact locked because the screen was recorded or shared.")
            }
        }
    }

    var needsRefresh: Bool {
        guard let inbox else { return false }
        return inbox.journalChanged || !inbox.hasContact
    }

    func refreshDirectory() async {
        guard snapshot != nil, needsRefresh, canSwitch else { return }
        await update(.list)
    }

    /// The new contact on the first call only. The list can appear again, for example after a tab
    /// switch, and must not highlight and announce the contact again.
    func takeArrival() -> Data? {
        guard !arrivalShown else { return nil }
        arrivalShown = newContact != nil
        return newContact
    }

    /// Keep the selected inbox in place until the user confirms the verified target.
    func previewRevocation(_ bytes: Data) async -> RevocationPreview? {
        guard snapshot != nil, canSwitch else { return nil }
        failure = nil
        let start = generation
        busy = true
        defer { if generation == start { busy = false } }
        do {
            let next = try await session.perform(.previewRevocation(bytes), reason: "")
            guard start == generation else { return nil }
            return next.revocationPreview
        } catch {
            guard start == generation else { return nil }
            await recover(
                from: error,
                requestsText("Pact could not verify the signed revocation for a saved device.")
            )
            return nil
        }
    }
}

/// The text form of a signed revocation.
public nonisolated enum RevocationText {
    static let prefix = "pact-revoke1:"

    /// The text of `data`, which the user can paste.
    public static func encode(_ data: Data) -> String {
        prefix + CapsuleText.encode(data).dropFirst(CapsuleText.prefix.count)
    }

    static func decode(_ text: String) -> Data? {
        guard text.utf8.count <= 11_000 else { return nil }
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard clean.hasPrefix(prefix),
            let data = CapsuleText.decode(CapsuleText.prefix + clean.dropFirst(prefix.count)),
            (1...8192).contains(data.count), encode(data) == clean
        else { return nil }
        return data
    }
}
