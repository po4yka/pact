// SPDX-License-Identifier: MPL-2.0

import Foundation
public import Observation

/// Why a pairing stopped.
public nonisolated enum PairingStopReason: Sendable, Equatable {
    /// The user said that the two codes are different.
    case mismatch
    /// The device may already have been saved.
    case outcomeUnknown
    /// The core did not accept the code that this phone scanned.
    case code
    /// A call failed for another reason.
    case failure
}

/// The step of the pairing flow (ADR-038, docs/DESIGN.md §5.4).
public nonisolated enum PairingStep: Sendable, Equatable {
    /// What the pairing does, and "Start pairing".
    case start
    /// This phone shows its own code of `exchange` (1 or 2). `scanned` is
    /// true after this phone scanned the code of the other phone: the
    /// comparison is ready, and its code stays hidden.
    case show(exchange: Int, scanned: Bool)
    /// This phone scans the code of the other phone for `exchange`.
    case scan(exchange: Int)
    /// The comparison of a code.
    case compare(PairingCode)
    /// The decision to add the contact, over the second comparison.
    case confirm(PairingCode)
    /// This phone saved the contact. The user waits for the other phone.
    case waiting
    /// The pairing stopped.
    case stopped(PairingStopReason)
}

/// The state and the actions of the pairing flow of the trial path
/// (ADR-038): two exchanges, each with a QR code on each phone and a
/// comparison of a code by two people, then the decision to add the
/// contact. The Android application has the same steps.
///
/// The model takes no protocol decision: the core checks each scanned
/// message. The model only orders the steps, and it stops at the first
/// error, because an error closes the exchange of the core. A stop locks
/// the session at once, so the keys of the exchange do not stay in memory
/// while the user reads the stop screen. While a call of the core runs,
/// each other action does nothing. The state keeps no key material: `part`
/// is one text of a QR part.
@Observable
public final class PairingModel {
    /// The time that one QR part stays on the screen.
    public static let partInterval: Duration = .milliseconds(250)
    /// The number of ignored scans in a row, with no progress, after which
    /// the reader starts again.
    public static let ignoredScanLimit = 20
    /// The number of exchanges: the offers, then the introductions.
    public static let exchanges = 2

    /// The current step.
    public private(set) var step = PairingStep.start
    /// The QR part that the show step shows now.
    public private(set) var part: String?
    /// The progress of the scan step. `nil` before the first part.
    public private(set) var progress: QrProgress?
    /// True when the camera of the scan step is not allowed.
    public private(set) var cameraDenied = false
    /// True while a call of the core runs.
    public private(set) var busy = false

    /// The name of this device while the user can change it: before the first offer.
    private(set) var deviceName: DeviceNameDraft?

    /// True after the first call for an offer. Until then, a close loses nothing.
    @ObservationIgnored private(set) var began = false
    @ObservationIgnored private var offeredName: String?
    @ObservationIgnored private let session: any PairingSession
    @ObservationIgnored private let exit: () -> Void
    @ObservationIgnored private let interval: Duration
    @ObservationIgnored private let sleep: @Sendable (Duration) async -> Void
    @ObservationIgnored private var parts: (any QrParts)?
    @ObservationIgnored private var reader: (any QrReader)?
    @ObservationIgnored private var pending: PairingCode?
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var ignored = 0
    /// True after `dispose()`. A call of the core that returns later then
    /// changes nothing: it starts no cycle and does not lock the session,
    /// which a new pairing may use already.
    @ObservationIgnored private var disposed = false

    /// Creates the flow. `exit` ends it and returns to the inbox. `sleep`
    /// waits between two QR parts; a test can replace it.
    public convenience init(
        session: any PairingSession,
        partInterval: Duration = PairingModel.partInterval,
        sleep: @escaping @Sendable (Duration) async -> Void = { try? await Task.sleep(for: $0) },
        exit: @escaping () -> Void
    ) {
        self.init(
            session: session,
            deviceName: nil,
            partInterval: partInterval,
            sleep: sleep,
            exit: exit
        )
    }

    /// Creates the flow with the name of this device, which the user can change on the start step.
    init(
        session: any PairingSession,
        deviceName: DeviceNameDraft?,
        partInterval: Duration = PairingModel.partInterval,
        sleep: @escaping @Sendable (Duration) async -> Void = { try? await Task.sleep(for: $0) },
        exit: @escaping () -> Void
    ) {
        self.session = session
        self.deviceName = deviceName
        self.interval = partInterval
        self.sleep = sleep
        self.exit = exit
    }

    /// True while a lock of the session loses the work of both people.
    var inProgress: Bool {
        switch step {
        case .start, .waiting, .stopped: false
        default: true
        }
    }

    /// Starts the first exchange: makes the offer of this phone and shows
    /// its code.
    public func start() async {
        guard step == .start, !busy else { return }
        if let deviceName {
            guard let name = deviceName.submit() else { return }
            offeredName = name
        }
        await exclusive { await self.begin(1) }
    }

    /// Opens the scanner: "Scan the other code". The reader of an earlier
    /// scan of this exchange keeps its parts.
    public func scan() {
        guard case .show(let exchange, scanned: false) = step, !busy else { return }
        let next: any QrReader
        if let reader {
            next = reader
        } else {
            do throws(PairingFailure) {
                next = try session.qrReader(Self.message(exchange))
            } catch {
                stop(.failure)
                return
            }
        }
        stopTicker()
        reader = next
        ignored = 0
        progress = Self.shown(try? next.progress())
        cameraDenied = false
        step = .scan(exchange: exchange)
    }

    /// Shows the code of this phone again from the scan step, so that the
    /// other phone can scan it first: "Show my code". The reader keeps the
    /// parts that it read.
    public func showCode() {
        guard case .scan(let exchange) = step, !busy else { return }
        show(exchange, scanned: false)
    }

    /// Gives one scanned text to the reader. The scanner calls it for each
    /// text that it reads.
    public func scanned(_ text: String) async {
        guard case .scan(let exchange) = step, let current = reader, !busy else { return }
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
            await exclusive { await self.finishScan(exchange) }
        }
    }

    /// Records whether the camera of the scan step is allowed.
    public func setCameraDenied(_ denied: Bool) {
        guard case .scan = step else { return }
        cameraDenied = denied
    }

    /// Opens the comparison: "The other phone has scanned it".
    public func otherScanned() {
        guard case .show(_, scanned: true) = step, let code = pending, !busy else { return }
        stopTicker()
        part = nil
        step = .compare(code)
    }

    /// "The codes match": the second exchange, or the decision to add the
    /// contact after the second code.
    public func codesMatch() async {
        guard case .compare(let code) = step, !busy else { return }
        if code.position < Self.exchanges {
            await exclusive { await self.begin(2) }
        } else {
            step = .confirm(code)
        }
    }

    /// "The codes are different": the pairing stops calmly, and nothing
    /// is saved.
    public func codesDiffer() {
        guard case .compare = step, !busy else { return }
        stop(.mismatch)
    }

    /// Cancels the decision to add the contact and returns to the
    /// comparison.
    public func cancelConfirm() {
        guard case .confirm(let code) = step, !busy else { return }
        step = .compare(code)
    }

    /// "Add contact": the core saves the link on this phone only.
    public func add() async {
        guard case .confirm = step else { return }
        await exclusive {
            do throws(PairingFailure) {
                try await self.session.pair()
                guard !self.disposed else { return }
                self.release()
                self.step = .waiting
            } catch {
                self.stop(error == .outcomeUnknown ? .outcomeUnknown : .failure)
            }
        }
    }

    /// "Done" of the wait: the flow ends, and the inbox shows the contact.
    public func done() {
        guard step == .waiting else { return }
        release()
        exit()
    }

    /// "Start again" after a stop. The stop locked the session already.
    public func startAgain() {
        guard case .stopped(let reason) = step, reason != .outcomeUnknown else { return }
        step = .start
    }

    /// True when the close button is there: each step except the wait,
    /// while no call of the core runs.
    public var canClose: Bool { step != .waiting && !busy }

    /// The close button. It abandons the pairing: the session ends and the
    /// flow returns to the inbox. At the wait it is "Done".
    public func close() {
        guard !busy else { return }
        if step == .waiting {
            done()
            return
        }
        release()
        if began { session.lock() }
        exit()
    }

    /// Drops the QR parts and the reader, and stops the cycle of the parts.
    /// The owner calls it before it drops the model.
    public func dispose() {
        disposed = true
        release()
    }

    private func begin(_ exchange: Int) async {
        began = true
        do throws(PairingFailure) {
            var bytes =
                try await exchange == 1
                ? session.offer(deviceName: offeredName) : session.introduce()
            defer { bytes.resetBytes(in: 0..<bytes.count) }
            guard !disposed else { return }
            deviceName = nil
            let next = try session.qrParts(Self.message(exchange), bytes: bytes)
            release()
            parts = next
            show(exchange, scanned: false)
        } catch {
            if error == .outcomeUnknown { deviceName = nil }
            stop(.failure)
        }
    }

    private func show(_ exchange: Int, scanned: Bool) {
        guard let current = parts, let first = nextPart(current) else { return }
        part = first
        progress = nil
        cameraDenied = false
        step = .show(exchange: exchange, scanned: scanned)
        stopTicker()
        let interval = interval
        let sleep = sleep
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                await sleep(interval)
                guard !Task.isCancelled, let self else { return }
                guard case .show = self.step, let next = self.nextPart(current) else { return }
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

    private func finishScan(_ exchange: Int) async {
        let bytes: Data?
        do throws(PairingFailure) {
            bytes = try reader?.message()
        } catch {
            restartReader()
            return
        }
        guard var bytes else { return }
        defer { bytes.resetBytes(in: 0..<bytes.count) }
        do throws(PairingFailure) {
            let code =
                try await exchange == 1
                ? session.compare(peer: bytes) : session.inspect(introduction: bytes)
            guard !disposed else { return }
            reader = nil
            pending = code
            show(exchange, scanned: true)
        } catch {
            stop(error == .rejected ? .code : .failure)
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

    /// Stops the pairing and locks the session at once.
    private func stop(_ reason: PairingStopReason) {
        guard !disposed else { return }
        release()
        session.lock()
        step = .stopped(reason)
    }

    private func release() {
        stopTicker()
        parts = nil
        reader = nil
        pending = nil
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

    private static func message(_ exchange: Int) -> PairingMessage {
        exchange == 1 ? .offer : .introduction
    }
}
