// SPDX-License-Identifier: MPL-2.0

import Dispatch
import ExchangeBindings
import Foundation
import PactCoreFFI
import PactPlatform
import Synchronization

nonisolated enum Step: Equatable, Sendable {
    case idle
    case admission(AdmissionView)
    case quorum(QuorumTrial, QuorumStep)
    case offer
    case firstCode(String)
    case introduction
    case secondCode(String)
    case paired
    case proposal(UInt64?)
    case challenge(ContactStep)
    case proof(UInt64?)
    case blocked, closedRequest
    case waiting(UInt64, updated: Bool)
    case review(String, UInt64)
    case sent(Bool)
    case received(ContactResult)
}

nonisolated enum Action: Sendable {
    case start, compare, introduce, pair, request, review, accept
    case admissionStart(AdmissionRole), admissionResume, admissionCancel
    case admissionSubmit(AdmissionAction), admissionExport(AdmissionView)
    case startQuorum(QuorumTrial)
    case quorum(QuorumTrial, QuorumAction)
    case inspect(android: Bool)
    case reply(Bool)
    case resend(Bool)
    case update(Update)
}

extension Action {
    nonisolated var isAdmission: Bool {
        switch self {
        case .admissionStart, .admissionResume, .admissionCancel, .admissionSubmit,
            .admissionExport:
            true
        default: false
        }
    }
}

extension AdmissionAction {
    nonisolated var readsPacket: Bool {
        switch self {
        case .readCard, .readSetup, .receive, .retry: true
        default: false
        }
    }
}

nonisolated enum ContactStep: Equatable, Sendable {
    case paired, review, sent
}

nonisolated enum Update: Sendable {
    case rotate(expiry: UInt64?)
    case challenge(ContactStep)
    case prove(expiry: UInt64?)
    case accept(ContactStep)
}

nonisolated final class Session: Sendable {
    private struct State {
        var closed = false
        var admission = false
        var files: Files?
        var core: Exchange?
        var vault: RustPactVault?
    }

    private static let queue = DispatchQueue(label: "dev.po4yka.pact.exchange")
    private let state = Mutex(State())
    private let signer = Signer()

    func invalidate() {
        let retired = state.withLock { current in
            let previous = current
            current = State(closed: true)
            return previous
        }
        retired.core?.lock()
        try? retired.vault?.lock()
        signer.invalidate()
        if let files = retired.files {
            Self.queue.async {
                try? files.removePackets()
                try? FileManager.default.removeItem(at: files.journal)
            }
        }
    }

    func run(_ action: Action, report: @escaping @Sendable (String) -> Void = { _ in }) async throws
        -> Step
    {
        signer.observe(report)
        defer { signer.observe(nil) }
        return try await withTaskCancellationHandler {
            try Task.checkCancellation()
            let next: Step
            if case .inspect(android: true) = action {
                next = try await inspectAndroid()
            } else {
                next = try await perform { try self.execute(action) }
            }
            try Task.checkCancellation()
            guard !state.withLock({ $0.closed }) else { throw ExchangeError.Cancelled }
            return next
        } onCancel: {
            self.invalidate()
        }
    }

    private func perform<T: Sendable>(
        _ operation: @escaping @Sendable () throws -> T
    ) async throws -> T {
        try await withCheckedThrowingContinuation { caller in
            Self.queue.async {
                caller.resume(with: Result(catching: operation))
            }
        }
    }

    private func inspectAndroid() async throws -> Step {
        let (digest, packet) = try await perform {
            guard let files = self.state.withLock({ $0.files }) else {
                throw ExchangeError.Cancelled
            }
            let digest = try files.read(.digest)
            guard digest.count == 32 else { throw ExchangeError.Storage }
            return (digest, try files.read(.packet))
        }
        try Task.checkCancellation()
        let list = try await Revocations.fetch()
        try Task.checkCancellation()
        return try await perform {
            guard let core = self.state.withLock({ $0.core }) else {
                throw ExchangeError.Cancelled
            }
            try core.trust(
                appDigest: digest,
                status: list.body,
                fetchedAt: list.timestamp,
                maxAge: list.maxAge
            )
            return .secondCode(try core.inspect(introduction: packet))
        }
    }

    private func openCore(admission: Bool = false) throws -> (Exchange, Files) {
        guard state.withLock({ !$0.closed && $0.core == nil }) else {
            throw ExchangeError.Cancelled
        }
        try signer.checkHardware()
        let files = try Files()
        let directory = try admission ? VaultDirectory.prepareAdmission() : VaultDirectory.prepare()
        let vault = try RustPactVault(
            directory: directory.location.path,
            storage: KeychainSecureStorage(
                service: admission
                    ? "dev.po4yka.pact.exchange.admission.vault"
                    : KeychainSecureStorage.defaultService,
                promptReason: String(localized: "Authorize the Stage B vault operation.")
            ),
            readBootTime: DeviceBootClock.read,
            protectFiles: directory.protectFiles
        )
        let core = try Exchange(
            native: signer,
            directory: files.journal.path,
            vault: vault.trialController
        )
        let active = state.withLock { current in
            if current.closed { return false }
            current.admission = admission
            current.files = files
            current.core = core
            current.vault = vault
            return true
        }
        guard active else {
            core.lock()
            throw ExchangeError.Cancelled
        }
        try files.verifyJournal()
        return (core, files)
    }

    private func start(trial: QuorumTrial? = nil) throws -> Step {
        let (core, _) = try openCore()
        if let trial {
            let card = try core.quorumStart(
                role: trial.role.binding,
                scope: trial.scope.binding,
                commonCircle: trial.commonCircle
            )
            try publish(card, kind: .pairing)
            return .quorum(trial, .receive(.card, 0))
        }
        try publish(core.offer(), kind: .pairing)
        return .offer
    }

    private enum Packet {
        case pairing, update, message, quorum, admission
    }

    private func publish(_ bytes: Data, kind: Packet) throws {
        let snapshot = state.withLock { $0 }
        guard let files = snapshot.files, let core = snapshot.core else {
            throw ExchangeError.Cancelled
        }
        try files.stage(bytes)
        switch kind {
        case .pairing: break
        case .update: try core.handoffUpdate(packet: bytes)
        case .message: try core.handoff(packet: bytes)
        case .quorum: try core.quorumHandoff(packet: bytes)
        case .admission:
            signer.report(String(localized: "Checking the export before local handoff…"))
            try core.admissionHandoff(packet: bytes)
        }
        try state.withLock {
            guard $0.core === core else { throw ExchangeError.Cancelled }
            try files.publish()
        }
    }

    private func update(_ step: Update, core: Exchange, files: Files) throws -> Step {
        func receive() throws -> Data {
            let bytes = try files.read(.packet)
            try files.removeOutput()
            return bytes
        }
        switch step {
        case .rotate(let expiry):
            try files.removeOutput()
            try publish(core.rotateKey(), kind: .update)
            return .proposal(expiry)
        case .challenge(let prior):
            try publish(core.challengeKey(packet: receive()), kind: .update)
            return .challenge(prior)
        case .prove(let expiry):
            try publish(core.proveKey(packet: receive()), kind: .update)
            return .proof(expiry)
        case .accept(let prior):
            try core.acceptKey(packet: receive())
            switch prior {
            case .paired: return .paired
            case .review: return .closedRequest
            case .sent: return .blocked
            }
        }
    }

    private func quorum(_ action: QuorumAction, core: Exchange, files: Files) throws -> QuorumStep {
        switch action {
        case .receive(let round, let count):
            let input = try files.read(.packet)
            let code: String?
            switch round {
            case .card: code = try core.quorumCard(packet: input)
            case .introduction: code = try core.quorumIntro(packet: input)
            }
            if let code { return .compare(round, code) }
            return .receive(round, count + 1)
        case .match(.card):
            try files.removeOutput()
            try publish(core.quorumIntroduce(), kind: .pairing)
            return .receive(.introduction, 0)
        case .match(.introduction):
            try files.removeOutput()
            return .review(Self.terms(try core.quorumConfirm()))
        case .vote:
            try files.removeOutput()
            if let packet = try core.quorumVote() {
                try publish(packet, kind: .quorum)
            }
            return .voted
        case .collect:
            let input = try files.read(.packet)
            try files.removeOutput()
            return QuorumStep(try core.quorumCollect(packet: input))
        case .apply:
            let input = try files.read(.packet)
            try files.removeOutput()
            return QuorumStep(try core.quorumApply(packet: input))
        case .send(let destination):
            try files.removeOutput()
            try publish(core.quorumSend(destination: destination.binding), kind: .quorum)
            return .exported(destination)
        }
    }

    private func execute(_ action: Action) throws -> Step {
        if action.isAdmission { return try executeAdmission(action) }
        if case .start = action { return try start() }
        if case .startQuorum(let trial) = action { return try start(trial: trial) }
        let snapshot = state.withLock { $0 }
        guard let files = snapshot.files, let core = snapshot.core else {
            throw ExchangeError.Cancelled
        }
        switch action {
        case .start, .startQuorum, .admissionStart, .admissionResume, .admissionCancel,
            .admissionSubmit, .admissionExport:
            throw ExchangeError.Rejected
        case .quorum(let trial, let action):
            return .quorum(trial, try quorum(action, core: core, files: files))
        case .compare:
            return .firstCode(try core.compare(peer: files.read(.packet)))
        case .introduce:
            try publish(core.introduce(), kind: .pairing)
            return .introduction
        case .inspect(android: true): throw ExchangeError.Rejected
        case .inspect(android: false):
            return .secondCode(try core.inspect(introduction: files.read(.packet)))
        case .pair:
            try core.pair()
            return .paired
        case .update(let step):
            return try update(step, core: core, files: files)
        case .request:
            let packet = try core.request()
            let expiry = try core.deadlineSeconds()
            try publish(packet, kind: .message)
            return .waiting(expiry, updated: false)
        case .review:
            let source = try core.review(capsule: files.read(.packet))
            let text = String(
                localized:
                    "Test contact check\nFrom paired device \(source)\nConfirm that you received this test request, or decline. No payment is authorized."
            )
            return .review(text, try core.deadlineSeconds())
        case .reply(let yes):
            try publish(core.reply(approve: yes), kind: .message)
            return .sent(yes)
        case .resend(let yes):
            try files.removeOutput()
            try publish(core.resendReply(), kind: .message)
            return .sent(yes)
        case .accept:
            return .received(try core.accept(capsule: files.read(.packet)))
        }
    }
}

private extension Session {
    nonisolated static func terms(_ review: QuorumReview) -> String {
        switch review.scope {
        case .identity:
            String(
                localized:
                    "Version 1 to 2 for the test identity. Remove test approval permission from Voter (\(review.voter)). Both management permissions remain. Collector and Voter must both sign. No payment is authorized."
            )
        case .relationship:
            String(
                localized:
                    "Version 1 to 2 for only the relationship with Relay. Remove test approval permission from Voter (\(review.voter)). Both management permissions remain. Collector and Voter must both sign. No payment is authorized."
            )
        }
    }

    nonisolated func admissionStep(_ view: AdmissionView, core: Exchange) throws -> Step {
        if view.hasPacket {
            signer.report(String(localized: "Preparing the saved packet…"))
            try publish(core.admissionPacket(), kind: .admission)
        }
        return .admission(view)
    }

    nonisolated func executeAdmission(_ action: Action) throws -> Step {
        switch action {
        case .admissionStart(let role):
            try signer.configure(.startAdmission)
            let (core, _) = try openCore(admission: true)
            return try admissionStep(core.admissionStart(role: role), core: core)
        case .admissionResume:
            try signer.configure(.resumeAdmission)
            let (core, _) = try openCore(admission: true)
            return .admission(try core.admissionResume())
        case .admissionCancel:
            let core: Exchange
            let current = state.withLock { $0 }
            if let active = current.core {
                guard current.admission else { throw ExchangeError.Rejected }
                core = active
            } else {
                core = try openCore(admission: true).0
            }
            try core.admissionCancel()
            try AdmissionKeys.remove()
            return .idle
        default: break
        }
        let snapshot = state.withLock { $0 }
        guard snapshot.admission, let files = snapshot.files, let core = snapshot.core else {
            throw ExchangeError.Cancelled
        }
        switch action {
        case .admissionSubmit(let action):
            let input = try action.readsPacket ? files.read(.admissionPacket) : Data()
            try files.removeOutput()
            signer.report(String(localized: "Checking the command in the vault…"))
            return try admissionStep(core.admissionSubmit(action: action, input: input), core: core)
        case .admissionExport(let view):
            try files.removeOutput()
            signer.report(String(localized: "Preparing the saved packet…"))
            try publish(core.admissionPacket(), kind: .admission)
            return .admission(view)
        default: throw ExchangeError.Rejected
        }
    }
}

extension Step {
    nonisolated var expired: Bool {
        let deadline: UInt64?
        switch self {
        case .review(_, let value), .waiting(let value, _): deadline = value
        case .proof(let value), .proposal(let value): deadline = value
        case .admission(let view): deadline = view.deadlineSeconds
        default: deadline = nil
        }
        guard let deadline else { return false }
        return RemainingTime(expiry: deadline, at: .now) == .expired
    }
}
