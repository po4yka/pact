// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import LocalAuthentication
    import Observation
    import PactCoreFFI
    import PactRequests

    /// One open trial session: its inbox and the request session of the core.
    struct TrialSession {
        let model: InboxModel
        let requests: TrialRequestSession
        var saved: SavedInbox? = nil
    }

    /// The content of the requests area of a debug build.
    enum TrialRequestsContent {
        /// No device passcode: the vault texts, and no session.
        case passcodeRequired
        /// No session now, for example while a recording runs: the practice.
        case practice
        /// The inbox of the open session.
        case inbox(InboxModel)
    }

    /// Holds the trial session of the process (ADR-038, debug and trial
    /// builds only; a release build does not compile it).
    ///
    /// The session lives in memory only and survives a background stay
    /// shorter than ``backgroundIdleLimit``. The vault still locks on each
    /// background entry. The session ends on a manual lock, a screen lock, a
    /// screen capture or recording, a background stay of the limit or more,
    /// and a device without a passcode. The clock is `ContinuousClock`,
    /// which counts the time while the device sleeps.
    @Observable
    final class TrialSessionHolder {
        /// The longest background stay that keeps the session.
        static let backgroundIdleLimit: Duration = .seconds(5 * 60)

        @ObservationIgnored private let limit: Duration
        @ObservationIgnored private let now: () -> ContinuousClock.Instant
        @ObservationIgnored private let sleep: @Sendable (Duration) async -> Void
        @ObservationIgnored private let open: () -> TrialSession?
        @ObservationIgnored private let deviceSecure: () -> Bool
        /// The camera of the pairing scan.
        @ObservationIgnored let scanner: PairingScanner

        private(set) var session: TrialSession?
        private(set) var secure = true
        private(set) var captured = false
        @ObservationIgnored private var backgroundSince: ContinuousClock.Instant?
        @ObservationIgnored private var timer: Task<Void, Never>?

        init(
            limit: Duration = backgroundIdleLimit,
            now: @escaping () -> ContinuousClock.Instant = { ContinuousClock.now },
            sleep: @escaping @Sendable (Duration) async -> Void = {
                try? await Task.sleep(for: $0)
            },
            open: @escaping () -> TrialSession?,
            deviceSecure: @escaping () -> Bool = TrialSessionHolder.hasDevicePasscode,
            scanner: PairingScanner = PairingCamera.scanner
        ) {
            self.scanner = scanner
            self.limit = limit
            self.now = now
            self.sleep = sleep
            self.open = open
            self.deviceSecure = deviceSecure
        }

        /// True when the device has a passcode. The keys of the session need it.
        nonisolated static func hasDevicePasscode() -> Bool {
            unsafe LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
        }

        /// The content of the requests area.
        var content: TrialRequestsContent {
            guard secure else { return .passcodeRequired }
            guard !captured, let session else { return .practice }
            return .inbox(session.model)
        }

        /// Checks the passcode, then opens the session when none is open: at
        /// the start, at each return to the foreground, and after a capture.
        /// A device without a passcode ends the session and drops it; the
        /// next check with a passcode opens a new one.
        func prepare() {
            endWhenDue()
            secure = deviceSecure()
            guard secure else {
                end()
                session = nil
                return
            }
            guard !captured, session == nil else { return }
            session = open()
        }

        enum ImportRoute {
            case requests, contacts, needsLock, unavailable
        }

        /// Takes the capsule of the share extension (ADR-056). One that Pact cannot take now stays in
        /// the App Group for the next activation.
        func receiveShared(_ url: URL) -> Bool {
            guard !captured, FileManager.default.fileExists(atPath: url.path())
            else { return false }
            prepare()
            return secure && session?.saved?.receiveShared(url) == true
        }

        func receive(_ url: URL) -> ImportRoute {
            guard !captured else { return .unavailable }
            prepare()
            guard secure else { return .needsLock }
            guard let saved = session?.saved else { return .unavailable }
            saved.receive(url)
            return url.pathExtension.lowercased() == "pactinvite" ? .contacts : .requests
        }

        /// The process entered the background. An open prompt is cancelled
        /// even when the session survives.
        func enterBackground() {
            session?.requests.cancelUnlock()
            session?.requests.signer.retire()
            guard session != nil, backgroundSince == nil else { return }
            guard limit > .zero else {
                end()
                return
            }
            backgroundSince = now()
            arm(limit)
        }

        /// The process returned to the foreground.
        func enterForeground() {
            endWhenDue()
            backgroundSince = nil
            timer?.cancel()
            timer = nil
            prepare()
        }

        /// A screen capture or recording started or stopped. A capture ends
        /// the session, and no session opens while it runs.
        func setCaptured(_ value: Bool) {
            guard value != captured else { return }
            captured = value
            if value { end(.capture) } else { prepare() }
        }

        /// Ends the session: a manual lock, "End session", the screen lock,
        /// a screenshot, or the background limit. The open prompt is
        /// cancelled and the inbox forgets everything; its next call of the
        /// core makes a new engine, which has no contact. The vault is not
        /// touched here.
        func end(_ reason: SavedInbox.LockReason? = nil) {
            timer?.cancel()
            timer = nil
            backgroundSince = nil
            if let saved = session?.saved { saved.lock(reason) } else { session?.model.lock() }
        }

        private func endWhenDue() {
            guard let since = backgroundSince else { return }
            if since.duration(to: now()) >= limit { end(.background) }
        }

        private func arm(_ delay: Duration) {
            timer?.cancel()
            let sleep = sleep
            timer = Task { [weak self] in
                await sleep(delay)
                guard !Task.isCancelled else { return }
                self?.fire()
            }
        }

        private func fire() {
            guard let since = backgroundSince else { return }
            let remaining = limit - since.duration(to: now())
            if remaining <= .zero {
                end(.background)
            } else {
                arm(remaining)
            }
        }
    }
#endif
