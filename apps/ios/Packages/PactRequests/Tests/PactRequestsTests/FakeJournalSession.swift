// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Synchronization

    @testable import PactCoreFFI
    @testable import PactRequests

    nonisolated func savedContact(_ id: UInt8, _ name: String = "Peer iPhone") -> SavedContact {
        SavedContact(id: Data([id]), name: name, fingerprint: "0000 000\(id)")
    }

    /// A journal in memory. The pairing calls go to `pairing`. The first pairing makes the card of
    /// this device, and a completed one adds `next`.
    nonisolated final class FakeJournalSession: JournalSession {
        struct State {
            var contacts: [SavedContact] = []
            var hasIdentity = false
            var next = savedContact(1)
            /// The device name of each call that can make the first card.
            var names: [String?] = []
            /// The contact and the operation that the journal restores.
            var selected: ResumedContact?
            var actions: [JournalAction] = []
            var records: [JournalRecord] = []
            /// The packet of each deferred request. Without it, the call fails.
            var packet: Data?
            /// The contact that the route of each capsule names.
            var sender: Data?
            /// The capsules that the user checked.
            var reviewed: [Data] = []
            var tasks: [RecoveryTask] = []
            var devices: [SavedDevice] = []
            var history: [TrustHistory] = []
            /// The data that a restore leaves on this phone.
            var recovered = ArchivedData(
                replacement: nil,
                contacts: [],
                history: [],
                haptics: nil
            )
            var keys = ReceiveGeneration(generation: 1, pending: [], overlap: false)
            /// The contacts whose key change a screen loaded.
            var rotations: [Data] = []
            /// The device of each signed revocation. Without it, the check fails.
            var preview: RevocationPreview?
            /// The signed revocation of this phone. The core gives it only after the signature.
            var revocation: Data?
            /// Each revocation that the user confirms fails.
            var failsRevocation = false
            /// The next portable calls fail.
            var fails = false
            /// The number of packet checks between two code parts.
            var handoffs = 0
            var unlockFailure: ApprovalError?
        }

        let state: Mutex<State>
        let pairing = FakePairingSession()

        init(contacts: [SavedContact] = [], hasIdentity: Bool = false) {
            state = Mutex(State(contacts: contacts, hasIdentity: hasIdentity))
        }

        var names: [String?] { state.withLock { $0.names } }

        func unlock(reason: String) async throws {
            if let failure = state.withLock({ $0.unlockFailure }) { throw failure }
        }

        func perform(_ action: JournalAction, reason: String) async throws -> JournalSnapshot {
            if case .previewRevocation = action, state.withLock({ $0.preview == nil }) {
                throw ApprovalError.internalFailure
            }
            if case .applyRevocation = action, state.withLock({ $0.failsRevocation }) {
                throw ApprovalError.internalFailure
            }
            return state.withLock {
                $0.actions.append(action)
                if case .select(let id) = action, $0.selected?.contact.id != id,
                    let contact = $0.contacts.first(where: { $0.id == id })
                {
                    $0.selected = ResumedContact(
                        contact: contact,
                        pending: false,
                        outgoing: nil,
                        review: nil,
                        reply: nil
                    )
                }
                var signed: Data?
                if case .createRevocation = action { signed = $0.revocation }
                return JournalSnapshot(
                    contacts: $0.contacts,
                    hasIdentity: $0.hasIdentity,
                    records: $0.records,
                    selected: $0.selected,
                    pausedRelationship: nil,
                    recoveryTasks: $0.tasks,
                    devices: $0.devices,
                    revocation: signed,
                    revocationPreview: $0.preview
                )
            }
        }

        func handoff() async throws -> Data? {
            state.withLock {
                $0.handoffs += 1
                return $0.selected?.outgoing ?? $0.selected?.reply
            }
        }

        func portable(
            _ action: PortableAction,
            deviceName: String?,
            reason: String
        ) async throws -> PortableResult {
            if state.withLock({ $0.fails }) { throw ApprovalError.internalFailure }
            switch action {
            case .sender: return .sender(state.withLock { $0.sender })
            case .circle: return .circle([])
            case .trustHistory: return .trustHistory(state.withLock { $0.history })
            case .recovered: return .recovered(state.withLock { $0.recovered })
            case .deviceKeys:
                return .deviceKeys(state.withLock { $0.keys })
            case .rotation(let id):
                state.withLock { $0.rotations.append(id) }
                return .rotation(DeviceRotation(phase: .idle, packet: Data()))
            case .restore, .remote:
                state.withLock {
                    $0.names.append(deviceName)
                    $0.hasIdentity = true
                }
                return .pendingCount(0)
            default: return .pendingCount(0)
            }
        }

        func normalizedDeviceName(_ raw: String) -> String? { pairing.normalizedDeviceName(raw) }

        func currentPairing() async throws(PairingFailure) -> PairingProgress? {
            try await pairing.currentPairing()
        }

        func startPairing(
            deviceName: String?,
            choice: PairingChoice
        ) async throws(PairingFailure) -> PairingProgress {
            let next = try await pairing.startPairing(deviceName: deviceName, choice: choice)
            saveIdentity(deviceName)
            return next
        }

        func joinPairing(
            deviceName: String?,
            choice: PairingChoice,
            packet: Data
        ) async throws(PairingFailure) -> PairingProgress {
            let next = try await pairing.joinPairing(
                deviceName: deviceName,
                choice: choice,
                packet: packet
            )
            saveIdentity(deviceName)
            return next
        }

        func receivePairing(_ packet: Data) async throws(PairingFailure) -> PairingProgress {
            saveContact(try await pairing.receivePairing(packet))
        }

        func confirmPairing(reason: String) async throws(PairingFailure) -> PairingProgress {
            saveContact(try await pairing.confirmPairing(reason: reason))
        }

        func closePairing() async throws(PairingFailure) { try await pairing.closePairing() }

        private func saveIdentity(_ deviceName: String?) {
            state.withLock {
                $0.names.append(deviceName)
                $0.hasIdentity = true
            }
        }

        private func saveContact(_ progress: PairingProgress) -> PairingProgress {
            guard progress.stage == .complete else { return progress }
            let contact = state.withLock {
                $0.contacts.append($0.next)
                return $0.next
            }
            return PairingProgress(
                initiator: progress.initiator,
                stage: progress.stage,
                packet: progress.packet,
                peerName: progress.peerName,
                peerVerified: progress.peerVerified,
                permissions: progress.permissions,
                contact: contact
            )
        }

        func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
            try pairing.qrParts(message, bytes: bytes)
        }

        func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
            try pairing.qrReader(message)
        }

        func lock() { pairing.lock() }
        func hasContact() async -> Bool { state.withLock { $0.selected != nil } }
        func request() async throws(RequestFailure) -> Data { throw RequestFailure() }
        func review(capsule: Data) async throws(RequestFailure) -> ApprovalReview {
            state.withLock { $0.reviewed.append(capsule) }
            throw RequestFailure()
        }
        func accept(reply: Data) async throws(RequestFailure) -> ApprovalOutcome {
            throw RequestFailure()
        }
        func decide(
            _ review: ApprovalReview,
            decision: ApprovalDecision,
            reason: @Sendable (AuthorizationStep) -> String,
            progress: @Sendable (AuthorizationStep) async -> Void
        ) async throws(ApprovalError) -> Data { throw .unavailable }
        func preview(_ draft: PaymentDraft) async throws(RequestFailure) -> PaymentClaimText {
            throw RequestFailure()
        }
        func requestDeferred(_ payment: PaymentDraft?) async throws(RequestFailure) -> Data {
            guard let packet = state.withLock({ $0.packet }) else { throw RequestFailure() }
            return packet
        }
        func requestPayment(_ draft: PaymentDraft) async throws(RequestFailure) -> Data {
            throw RequestFailure()
        }
        func previewAction(_ draft: ActionDraft) async throws(RequestFailure) -> ApprovalTerms {
            throw RequestFailure()
        }
        func requestAction(_ terms: ApprovalTerms) async throws(RequestFailure) -> Data {
            throw RequestFailure()
        }
        func requestTerms(_ draft: ActionDraft, deferred: Bool)
            async throws(RequestFailure) -> Data
        {
            throw RequestFailure()
        }
    }
#endif
