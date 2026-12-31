// SPDX-License-Identifier: MPL-2.0

import Foundation
public import Observation
public import PactCoreFFI

/// Why a pairing stopped on this screen. The journal keeps the last step.
public nonisolated enum PairingStopReason: Sendable, Equatable {
    /// Pact cannot confirm whether the last step was saved.
    case outcomeUnknown
    /// A call failed for another reason.
    case failure
}

/// Why the screen shows the same step again. Nothing is lost.
public nonisolated enum PairingNotice: Sendable, Equatable {
    /// The core did not accept the code for this step.
    case code
    /// The first code does not agree with the answer about the person.
    case person
    /// The second code does not agree with this step or with the answer about the person.
    case offer
    /// The core cannot start a pairing with the answer about the person.
    case refused
    /// The user cancelled a system prompt.
    case cancelled
    /// The biometric key of this phone stopped (ADR-054).
    case biometricKeyEnded
    /// The check of the biometric key did not pass.
    case biometricCheckFailed
    /// Too many attempts locked the biometrics.
    case biometricKeyLocked
    /// Pact cannot use Face ID or Touch ID now.
    case biometricKeyBlocked
    /// The biometric key cannot be read and the reason is not known.
    case biometricKeyUnreadable
}

/// The step of the pairing flow (ADR-049, docs/DESIGN.md §5.4).
public nonisolated enum PairingStep: Sendable, Equatable {
    /// The question about the person, and the two ways to start.
    case start
    /// This phone shows its own code.
    case show(PairingProgress)
    /// This phone scans the code with this number.
    case scan(Int)
    /// The confirmation before this phone signs.
    case review(PairingProgress)
    /// Both phones saved the contact.
    case added(PairingProgress)
    /// The pairing stopped on this screen.
    case stopped(PairingStopReason)
}

/// The state and the actions of the pairing in person on the trial path
/// (ADR-049). The two phones show five codes in turn. The Android application
/// has the same steps.
///
/// The model takes no protocol decision: the core checks each scanned message
/// and saves each step. The model shows the step that the core gives, also
/// after a lock or a restart. A wrong code or a cancelled prompt returns to the
/// same step. While a call of the core runs, each other action does nothing.
/// The state keeps no key material: `part` is one text of a QR part.
@Observable
public final class PairingModel {
    /// The time that one QR part stays on the screen.
    public static let partInterval: Duration = .milliseconds(250)
    /// The number of ignored scans in a row, with no progress, after which
    /// the reader starts again.
    public static let ignoredScanLimit = 20

    /// The current step.
    public private(set) var step = PairingStep.start
    /// Why the step is on the screen again. The next action removes it.
    public private(set) var notice: PairingNotice?
    /// The QR part that the show step shows now.
    public private(set) var part: String?
    /// The progress of the scan step. `nil` before the first part.
    public private(set) var progress: QrProgress?
    /// True when the camera of the scan step is not allowed.
    public private(set) var cameraDenied = false
    /// True while a call of the core runs.
    public private(set) var busy = false

    /// The answer to the question about the person.
    let person: PairingPerson
    /// The name of this device while the user can change it: before the first card.
    private(set) var deviceName: DeviceNameDraft?

    /// The step that the core saved. `nil` before the first one.
    private(set) var saved: PairingProgress?
    @ObservationIgnored private let session: any PairingSession
    @ObservationIgnored private let exit: () -> Void
    @ObservationIgnored private let interval: Duration
    @ObservationIgnored private let sleep: @Sendable (Duration) async -> Void
    @ObservationIgnored private var name: String?
    @ObservationIgnored private var parts: (any QrParts)?
    @ObservationIgnored private var reader: (any QrReader)?
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var ignored = 0
    /// True after `dispose()`. A call of the core that returns later then
    /// changes nothing: it starts no cycle and does not lock the session,
    /// which a new pairing may use already.
    @ObservationIgnored private var disposed = false

    /// Creates the flow. `exit` ends it and returns to the inbox. `sleep`
    /// waits between two QR parts; a test can replace it.
    init(
        session: any PairingSession,
        contacts: [SavedContact] = [],
        deviceName: DeviceNameDraft? = nil,
        partInterval: Duration = PairingModel.partInterval,
        sleep: @escaping @Sendable (Duration) async -> Void = { try? await Task.sleep(for: $0) },
        exit: @escaping () -> Void
    ) {
        self.session = session
        person = PairingPerson(contacts: contacts)
        self.deviceName = deviceName
        interval = partInterval
        self.sleep = sleep
        self.exit = exit
    }

    /// True while both people work on the pairing: the screen stays on.
    var inProgress: Bool {
        switch step {
        case .start, .added, .stopped: false
        case .show, .scan, .review: true
        }
    }

    /// True when a lock pauses the pairing: the journal has its step.
    var pauses: Bool { inProgress && saved != nil }

    /// True when a close drops a pairing that is not finished.
    var losesPairing: Bool { pauses && saved?.stage != .complete }

    /// The contact that this pairing added. `nil` for a contact who has the same phone as before.
    var added: Data? {
        guard let saved, let contact = saved.contact else { return nil }
        let samePhone = saved.replacedName != nil && !saved.blocksReplaced
        let remote = person.contacts.contains {
            $0.remote != nil && $0.fingerprint == contact.fingerprint
        }
        return samePhone || remote ? nil : contact.id
    }

    /// Continues a pairing that a lock or a restart interrupted.
    public func resume() async {
        guard step == .start, saved == nil else { return }
        await exclusive {
            do throws(PairingFailure) {
                let current = try await self.session.currentPairing()
                guard !self.disposed else { return }
                if let current { self.show(current) }
            } catch {
                self.stop(error)
            }
        }
    }

    /// "Show the first code": this phone starts the pairing.
    public func start() async {
        guard step == .start, !busy, let choice = checkedChoice() else { return }
        await exclusive {
            await self.call(rejected: .refused) { () throws(PairingFailure) in
                try await self.session.startPairing(deviceName: self.name, choice: choice)
            }
        }
    }

    /// "Scan the first code": the other phone starts the pairing.
    public func join() {
        guard step == .start, !busy, checkedChoice() != nil else { return }
        openReader(1)
    }

    /// Opens the scanner: "Scan the other code". The reader of an earlier
    /// scan of this step keeps its parts.
    public func scan() {
        guard case .show(let current) = step, !busy, current.stage != .complete,
            let shown = current.shownCode
        else { return }
        openReader(shown + 1)
    }

    /// Goes back from the scan step to the code of this phone, or to the start
    /// before the first code. The reader keeps the parts that it read.
    public func showCode() {
        guard case .scan = step, !busy else { return }
        notice = nil
        if let saved { show(saved) } else { step = .start }
    }

    /// Gives one scanned text to the reader. The scanner calls it for each
    /// text that it reads.
    public func scanned(_ text: String) async {
        guard case .scan(let code) = step, let current = reader, !busy else { return }
        let received: QrProgress?
        do throws(PairingFailure) {
            received = try current.receive(text)
        } catch {
            stop(.failure)
            return
        }
        guard let received else {
            ignored += 1
            if showReaderProgress(current), ignored >= Self.ignoredScanLimit { restartReader() }
            return
        }
        ignored = 0
        progress = Self.shown(received)
        if received.complete {
            await exclusive { await self.finishScan(code) }
        }
    }

    /// Records whether the camera of the scan step is allowed.
    public func setCameraDenied(_ denied: Bool) {
        guard case .scan = step else { return }
        cameraDenied = denied
    }

    /// The user confirms the step: this phone signs its messages. No scan can correct a step
    /// that the core rejects here, so the pairing stops.
    public func confirm() async {
        guard case .review = step else { return }
        await exclusive {
            self.notice = nil
            await self.call(rejected: nil) { () throws(PairingFailure) in
                try await self.session.confirmPairing(reason: ApprovalPromptReason.pairing)
            }
        }
    }

    /// Ends the flow after the contact is saved. The core then drops the last
    /// code, so the other phone cannot scan it any more.
    public func finish() async {
        guard saved?.stage == .complete else { return }
        await exclusive {
            if case .show = self.step { await self.leave(drop: true) } else { self.quit() }
        }
    }

    /// "Start again" after a stop. The journal keeps the step.
    public func startAgain() async {
        guard step == .stopped(.failure), !busy else { return }
        saved = nil
        step = .start
        await resume()
    }

    /// True when the close button is there: on each step before "Contact added".
    var hasClose: Bool {
        if case .added = step { false } else { true }
    }

    /// True after the core saved a step of this pairing.
    var began: Bool { saved != nil }

    /// The close button. It drops an unfinished pairing and returns to the inbox. With the last
    /// code on the screen the pairing stays in the journal, because the other phone possibly did
    /// not scan that code.
    public func close() async {
        guard hasClose, !busy else { return }
        await exclusive { await self.leave(drop: self.losesPairing) }
    }

    private func leave(drop: Bool) async {
        do throws(PairingFailure) {
            if drop { try await session.closePairing() }
            quit()
        } catch {
            stop(error)
        }
    }

    private func quit() {
        guard !disposed else { return }
        release()
        exit()
    }

    /// Drops the QR parts and the reader, and stops the cycle of the parts.
    /// The owner calls it before it drops the model.
    public func dispose() {
        disposed = true
        release()
    }

    /// The complete answer of the user, with an accepted name of this device.
    private func checkedChoice() -> PairingChoice? {
        notice = nil
        guard let choice = person.choice else { return nil }
        if let deviceName {
            guard let accepted = deviceName.submit() else { return nil }
            name = accepted
        }
        return choice
    }

    /// Shows the step that `body` gives. After a cancelled prompt, shows the saved step again.
    /// The same applies when the core rejects the call and `rejected` gives the reason.
    private func call(
        rejected: PairingNotice?,
        _ body: () async throws(PairingFailure) -> PairingProgress
    ) async {
        do throws(PairingFailure) {
            let next = try await body()
            guard !disposed else { return }
            show(next)
        } catch {
            let notice: PairingNotice? =
                switch error {
                case .rejected: rejected
                case .unavailable: saved == nil ? .refused : nil
                case .cancelled: .cancelled
                case .biometricKeyEnded: .biometricKeyEnded
                case .biometricCheckFailed: .biometricCheckFailed
                case .biometricKeyLocked: .biometricKeyLocked
                case .biometricKeyBlocked: .biometricKeyBlocked
                case .biometricKeyUnreadable: .biometricKeyUnreadable
                case .outcomeUnknown, .failure: nil
                }
            if let notice { await showAgain(notice) } else { stop(error) }
        }
    }

    private func showAgain(_ notice: PairingNotice) async {
        guard !disposed else { return }
        do throws(PairingFailure) {
            let current = try await session.currentPairing()
            guard !disposed else { return }
            if let current {
                show(current)
            } else {
                guard saved == nil else { return stop(.failure) }
                release()
                step = .start
            }
            self.notice = notice
        } catch {
            stop(error)
        }
    }
}

/// The QR codes of the flow: the cycle of the shown parts, and the reader.
extension PairingModel {
    /// Shows a step of the core.
    private func show(_ current: PairingProgress) {
        if saved != current { release() }
        saved = current
        deviceName = nil
        notice = nil
        switch current.stage {
        case .review, .finish: step = .review(current)
        case .complete where current.packet.isEmpty: step = .added(current)
        case .offer, .confirmation, .complete: cycle(current)
        }
    }

    private func cycle(_ current: PairingProgress) {
        guard let code = current.shownCode else { return stop(.failure) }
        if parts == nil {
            do throws(PairingFailure) {
                parts = try session.qrParts(PairingMessage(code: code), bytes: current.packet)
            } catch {
                return stop(.failure)
            }
        }
        guard let shown = parts, let first = nextPart(shown) else { return }
        part = first
        progress = nil
        cameraDenied = false
        step = .show(current)
        stopTicker()
        let interval = interval
        let sleep = sleep
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                await sleep(interval)
                guard !Task.isCancelled, let self else { return }
                guard case .show = self.step, let next = self.nextPart(shown) else { return }
                self.part = next
            }
        }
    }

    /// The next part of `current`, or `nil` after a failure, which stops
    /// the pairing.
    private func nextPart(_ current: any QrParts) -> String? {
        do throws(PairingFailure) {
            return try current.next()
        } catch {
            stop(.failure)
            return nil
        }
    }

    private func openReader(_ code: Int) {
        let next: any QrReader
        if let reader {
            next = reader
        } else {
            do throws(PairingFailure) {
                next = try session.qrReader(PairingMessage(code: code))
            } catch {
                return stop(.failure)
            }
        }
        stopTicker()
        reader = next
        ignored = 0
        notice = nil
        progress = Self.shown(try? next.progress())
        cameraDenied = false
        step = .scan(code)
    }

    private func finishScan(_ code: Int) async {
        let bytes: Data?
        do throws(PairingFailure) {
            bytes = try reader?.message()
        } catch {
            restartReader()
            return
        }
        guard let bytes else { return }
        reader = nil
        let rejected: PairingNotice = code == 1 ? .person : code == 2 ? .offer : .code
        await call(rejected: rejected) { () throws(PairingFailure) in
            if code == 1 {
                guard let choice = self.person.choice else { throw .failure }
                return try await self.session.joinPairing(
                    deviceName: self.name,
                    choice: choice,
                    packet: bytes
                )
            }
            return try await self.session.receivePairing(bytes)
        }
    }

    /// Shows the count of `current` after an ignored text: the reader drops
    /// all parts after a wrong message, so the line must not keep the old
    /// count. Gives false after a failure, which stops the pairing.
    private func showReaderProgress(_ current: any QrReader) -> Bool {
        let now: QrProgress
        do throws(PairingFailure) {
            now = try current.progress()
        } catch {
            stop(.failure)
            return false
        }
        let shown = Self.shown(now)
        if shown != progress {
            if shown == nil { ignored = 0 }
            progress = shown
        }
        return true
    }

    /// Drops the parts of the reader, so that the scan starts again.
    private func restartReader() {
        guard let current = reader else { return }
        ignored = 0
        do throws(PairingFailure) {
            try current.reset()
            progress = nil
        } catch {
            stop(.failure)
        }
    }

    /// Stops the flow on this screen. The session locks, because the state of
    /// its exchange is not known.
    private func stop(_ failure: PairingFailure) {
        guard !disposed else { return }
        release()
        session.lock()
        step = .stopped(failure == .outcomeUnknown ? .outcomeUnknown : .failure)
    }

    private func release() {
        stopTicker()
        parts = nil
        reader = nil
        part = nil
        progress = nil
        cameraDenied = false
        ignored = 0
    }

    private func stopTicker() {
        ticker?.cancel()
        ticker = nil
    }

    private func exclusive(_ body: () async -> Void) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        await body()
    }

    /// The progress line shows no count before the first part.
    private static func shown(_ progress: QrProgress?) -> QrProgress? {
        guard let progress, progress.read > 0 else { return nil }
        return progress
    }
}
