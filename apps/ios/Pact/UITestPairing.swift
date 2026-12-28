// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactRequests
    import SwiftUI

    /// The other phone of the pairing UI tests: a second trial engine in the
    /// same process. The simulator has no camera, so each direction of the
    /// exchange goes through the QR text codec of the core: the peer reads
    /// the parts of this phone, and the scanner slot gives this phone the
    /// parts of the peer. Only the QR image and the camera are not in the
    /// test. The peer starts the pairing when this phone scans first.
    @MainActor
    final class UITestPairingPeer {
        private let engine: any TrialEngine
        private var parts: [PairingMessage: any TrialQrParts] = [:]
        private var began = false

        /// With this argument, the peer puts its own signed revocation on the pasteboard after the
        /// pairing, as a contact who lost this phone would send it.
        static let revocationArgument = "-PactUITestRevocation"

        /// The device name of the peer.
        static let deviceName = "Test iPhone"

        init() throws(TrialFailure) {
            engine = try TrialEngines.make(
                signer: PromptFreeTrialSigner(),
                authorizationPrompts: TrialRequestSession.authorizationPrompts
            )
        }

        /// Shows the first code, when this phone did not show it.
        func start() async {
            guard !began else { return }
            began = true
            let first = try? await engine.startPairing(
                deviceName: Self.deviceName,
                choice: .newContact
            )
            if let first { show(first) }
        }

        /// The next QR text of the peer for `message`, or `nil` while the
        /// peer has no such message.
        func next(_ message: PairingMessage) -> String? {
            try? parts[message]?.next()
        }

        /// Reads the message of this phone through the QR codec, then makes
        /// the next message of the peer.
        func read(_ message: PairingMessage, bytes: Data) async {
            let joins = !began
            began = true
            guard let received = Self.scan(message, bytes: bytes) else { return }
            do throws(TrialFailure) {
                let next =
                    joins
                    ? try await engine.joinPairing(
                        deviceName: Self.deviceName,
                        choice: .newContact,
                        packet: received
                    ) : try await engine.receivePairing(received)
                switch next.stage {
                case .review, .finish: show(try await engine.confirmPairing())
                case .offer, .confirmation: show(next)
                case .complete:
                    show(next)
                    await copyRevocation()
                }
            } catch {
                parts = [:]
            }
        }

        private func copyRevocation() async {
            guard ProcessInfo.processInfo.arguments.contains(Self.revocationArgument),
                let engine = engine as? any SavedTrialEngine,
                let event = try? await engine.perform(.createRevocation).revocation
            else { return }
            UIPasteboard.general.string = RevocationText.encode(event)
        }

        private func show(_ progress: PairingProgress) {
            guard let code = progress.shownCode, !progress.packet.isEmpty else { return }
            let message = PairingMessage(code: code)
            parts[message] = try? TrialQr.parts(TrialQrKind(message), bytes: progress.packet)
        }

        private static func scan(_ message: PairingMessage, bytes: Data) -> Data? {
            let kind = TrialQrKind(message)
            guard let sender = try? TrialQr.parts(kind, bytes: bytes),
                let reader = try? TrialQr.reader(kind)
            else { return nil }
            for _ in 0..<(4 * sender.total + 8) {
                guard let text = try? sender.next() else { return nil }
                _ = try? reader.receive(text)
                if let received = try? reader.message() { return received }
            }
            return nil
        }
    }

    /// The pairing session of the UI tests: the session of this phone, and
    /// the peer, which reads each code that this phone shows.
    nonisolated final class UITestPairingSession: PairingSession {
        private let base: TrialRequestSession
        private let peer: UITestPairingPeer

        init(base: TrialRequestSession, peer: UITestPairingPeer) {
            self.base = base
            self.peer = peer
        }

        func normalizedDeviceName(_ raw: String) -> String? { base.normalizedDeviceName(raw) }

        func currentPairing() async throws(PairingFailure) -> PairingProgress? {
            try await base.currentPairing()
        }

        func startPairing(
            deviceName: String?,
            choice: PairingChoice
        ) async throws(PairingFailure) -> PairingProgress {
            try await base.startPairing(deviceName: deviceName, choice: choice)
        }

        func joinPairing(
            deviceName: String?,
            choice: PairingChoice,
            packet: Data
        ) async throws(PairingFailure) -> PairingProgress {
            try await base.joinPairing(deviceName: deviceName, choice: choice, packet: packet)
        }

        func receivePairing(_ packet: Data) async throws(PairingFailure) -> PairingProgress {
            try await base.receivePairing(packet)
        }

        func confirmPairing(reason: String) async throws(PairingFailure) -> PairingProgress {
            try await base.confirmPairing(reason: reason)
        }

        func closePairing() async throws(PairingFailure) { try await base.closePairing() }

        func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
            let parts = try base.qrParts(message, bytes: bytes)
            let peer = peer
            Task { @MainActor in await peer.read(message, bytes: bytes) }
            return parts
        }

        func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
            try base.qrReader(message)
        }

        func lock() { base.lock() }
    }

    /// The scanner slot of the pairing UI tests. It first gives a text that
    /// is not a part, which the reader ignores, then the parts of the peer.
    /// With `denied`, the camera is not allowed.
    struct UITestPairingScanner: View {
        let request: PairingScanRequest
        let peer: UITestPairingPeer
        let denied: Bool

        var body: some View {
            Color(uiColor: .secondarySystemBackground)
                .accessibilityHidden(true)
                .task {
                    request.onCameraDenied(denied)
                    guard !denied else { return }
                    request.onText("NOT A PACT CODE")
                    if request.message == .offer { await peer.start() }
                    while !Task.isCancelled {
                        if let text = peer.next(request.message) { request.onText(text) }
                        try? await Task.sleep(for: .milliseconds(40))
                    }
                }
        }
    }
#endif
