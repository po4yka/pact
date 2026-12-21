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
    /// test.
    @MainActor
    final class UITestPairingPeer {
        private let engine: any TrialEngine
        private var parts: [PairingMessage: any TrialQrParts] = [:]
        private var started = false

        /// The device name of the peer.
        static let deviceName = "Test iPhone"

        init() throws(TrialFailure) {
            engine = try TrialEngines.make(
                signer: PromptFreeTrialSigner(),
                authorizationPrompts: TrialRequestSession.authorizationPrompts
            )
        }

        /// Makes the offer of the peer.
        func start() async {
            guard !started else { return }
            started = true
            guard let offer = try? await engine.offer(deviceName: Self.deviceName) else { return }
            parts[.offer] = try? TrialQr.parts(.offer, bytes: offer)
        }

        /// The next QR text of the peer for `message`, or `nil` while the
        /// peer has no such message.
        func next(_ message: PairingMessage) -> String? {
            try? parts[message]?.next()
        }

        /// Reads the message of this phone through the QR codec, then makes
        /// the next message of the peer.
        func read(_ message: PairingMessage, bytes: Data) async {
            await start()
            let kind: TrialQrKind = message == .offer ? .offer : .introduction
            guard let sender = try? TrialQr.parts(kind, bytes: bytes),
                let reader = try? TrialQr.reader(kind)
            else { return }
            var received: Data?
            for _ in 0..<(4 * sender.total + 8) {
                guard let text = try? sender.next() else { return }
                _ = try? reader.receive(text)
                received = try? reader.message()
                if received != nil { break }
            }
            guard let received else { return }
            switch message {
            case .offer:
                guard (try? await engine.compare(peer: received)) != nil,
                    let introduction = try? await engine.introduce()
                else { return }
                parts[.introduction] = try? TrialQr.parts(.introduction, bytes: introduction)
            case .introduction:
                guard (try? await engine.inspect(introduction: received)) != nil else { return }
                try? await engine.pair()
            }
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

        func offer(deviceName: String?) async throws(PairingFailure) -> Data {
            try await base.offer(deviceName: deviceName)
        }

        func compare(peer: Data) async throws(PairingFailure) -> PairingCode {
            try await base.compare(peer: peer)
        }

        func introduce() async throws(PairingFailure) -> Data { try await base.introduce() }

        func inspect(introduction: Data) async throws(PairingFailure) -> PairingCode {
            try await base.inspect(introduction: introduction)
        }

        func pair() async throws(PairingFailure) { try await base.pair() }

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
                    while !Task.isCancelled {
                        if let text = peer.next(request.message) { request.onText(text) }
                        try? await Task.sleep(for: .milliseconds(40))
                    }
                }
        }
    }
#endif
