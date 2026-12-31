// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Dispatch
    import Foundation
    import PactCoreFFI
    import PactHandover
    import PactPlatform
    import PactRequests
    import Synchronization
    import SwiftUI
    import UIKit

    /// The trial scenarios of the UI tests. A debug build with the fake core
    /// reads `-PactUITestTrial <scenario>`. The simulator has no passcode
    /// and no prompt that a test can answer, so these scenarios replace the
    /// passcode check and the system prompt, and an in-process peer plays the
    /// contact. A release build compiles none of it.
    enum UITestTrial: String {
        /// The device has no passcode.
        case noPasscode
        /// A session with no contact.
        case noContact
        /// A session paired with the in-process peer.
        case paired
        /// Paired, and the request of the peer is open in the inbox.
        case incoming
        /// Paired, and the request of the peer is on the pasteboard.
        case pasteboard
        /// No contact, and an in-process peer to pair with.
        case pairing
        /// No contact, and the camera is not allowed.
        case pairingNoCamera
        /// The saved directory with a journal in memory, and an in-process peer to pair with.
        case savedPairing
        case pairingUnsupported

        static let argument = "-PactUITestTrial"

        static func scenario(arguments: [String]) -> Self? {
            guard arguments.contains(UITestFakeCore.launchArgument),
                let index = arguments.firstIndex(of: argument),
                arguments.indices.contains(index + 1)
            else { return nil }
            return Self(rawValue: arguments[index + 1])
        }

        /// The holder of the scenario.
        func holder() -> TrialSessionHolder {
            let scenario = self
            if [.pairing, .pairingNoCamera, .pairingUnsupported, .savedPairing].contains(self) {
                return pairingHolder(denied: self == .pairingNoCamera)
            }
            return TrialSessionHolder(
                open: {
                    let requests = TrialRequestSession(signer: PromptFreeTrialSigner())
                    let model = InboxModel(session: requests, carrier: CarrierExplanation())
                    Task { await scenario.prepare(requests, model) }
                    return TrialSession(model: model, requests: requests)
                },
                deviceSecure: { scenario != .noPasscode }
            )
        }

        /// A session with no contact, whose pairing goes to an in-process
        /// peer. Each new session has a new peer.
        private func pairingHolder(denied: Bool) -> TrialSessionHolder {
            let current = UITestPairingCurrent()
            let saved = self == .savedPairing
            return TrialSessionHolder(
                open: {
                    let signer = PromptFreeTrialSigner()
                    let requests = TrialRequestSession(signer: signer, persistent: saved)
                    guard let peer = try? UITestPairingPeer() else { return nil }
                    current.peer = peer
                    if saved {
                        let session = UITestSavedSession(
                            base: requests,
                            signer: signer,
                            peer: peer
                        )
                        return TrialSession(
                            model: InboxModel(session: requests),
                            requests: requests,
                            saved: SavedInbox(session: session)
                        )
                    }
                    let pairing = UITestPairingSession(base: requests, peer: peer)
                    let model = InboxModel(
                        session: requests,
                        pairing: pairing,
                        carrier: CarrierExplanation()
                    )
                    return TrialSession(model: model, requests: requests)
                },
                deviceSecure: { true },
                scanner: PairingScanner { request in
                    if self == .pairingUnsupported {
                        PairingCamera(request: request)
                    } else if let peer = current.peer {
                        UITestPairingScanner(request: request, peer: peer, denied: denied)
                    }
                }
            )
        }

        private func prepare(_ requests: TrialRequestSession, _ model: InboxModel) async {
            guard self != .noPasscode, self != .noContact else { return }
            do throws(TrialFailure) {
                let peer = try TrialEngines.make(
                    signer: PromptFreeTrialSigner(),
                    authorizationPrompts: TrialRequestSession.authorizationPrompts
                )
                let local = try requests.currentEngine()
                try await Self.pair(local, peer)
                UITestTrialPeer.current = peer
                switch self {
                case .incoming:
                    let capsule = try await peer.requestContactCheck()
                    await model.paste(CapsuleText.encode(capsule))
                case .pasteboard:
                    let capsule = try await peer.requestContactCheck()
                    UIPasteboard.general.string = CapsuleText.encode(capsule)
                    await model.refresh()
                case .paired, .noPasscode, .noContact, .pairing, .pairingNoCamera,
                    .pairingUnsupported, .savedPairing:
                    await model.refresh()
                }
            } catch {
                await model.refresh()
            }
        }

        /// The five codes of a pairing in person.
        static func pair(_ a: any TrialEngine, _ b: any TrialEngine) async throws(TrialFailure) {
            let first = try await a.startPairing(
                deviceName: TrialDeviceName.fallback,
                choice: .newContact
            )
            let second = try await b.joinPairing(
                deviceName: UITestPairingPeer.deviceName,
                choice: .newContact,
                packet: first.packet
            )
            _ = try await a.receivePairing(second.packet)
            _ = try await b.receivePairing(try await a.confirmPairing().packet)
            _ = try await a.receivePairing(try await b.confirmPairing().packet)
            _ = try await b.receivePairing(try await a.confirmPairing().packet)
            try await a.closePairing()
        }
    }

    /// The pairing peer of the open session.
    final class UITestPairingCurrent {
        var peer: UITestPairingPeer?
    }

    /// The peer of the running scenario, kept alive for the test.
    enum UITestTrialPeer {
        @MainActor static var current: (any TrialEngine)?
    }

    /// A trial signer with software keys and no system prompt. Only the UI
    /// tests and the unit tests use it.
    nonisolated final class PromptFreeTrialSigner: TrialDecisionSigner, TrialManagementSigner {
        private struct Keys {
            let classic: P256.Signing.PrivateKey
            let quantum: MLDSA87.PrivateKey
        }

        private struct State {
            var keys: Keys?
            var management: Keys?
            var decision: TrialDecisionContext?
            var retired = false
            var failure: ApprovalError?
            var cancelAt: Int?
            var holdAt: Int?
        }

        private let state = Mutex(State())
        private let released = DispatchSemaphore(value: 0)

        /// Makes the signer. `cancelAt` cancels the prompt of that step, as
        /// a user who taps Cancel. `holdAt` keeps the prompt of that step
        /// open until `retire`, which cancels it.
        init(cancelAt: Int? = nil, holdAt: Int? = nil) {
            state.withLock {
                $0.cancelAt = cancelAt
                $0.holdAt = holdAt
            }
        }

        func approvalKeys() throws(TrialFailure) -> TrialKeys { Self.public(try keys(\.keys)) }

        func managementKeys() throws(TrialFailure) -> TrialKeys {
            Self.public(try keys(\.management))
        }

        func signClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            try classic(message, step: step, keys: \.keys)
        }

        func signQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure) -> Data {
            try quantum(message, step: step, keys: \.keys)
        }

        /// The fake phone did not turn the biometric key on.
        func biometricKeys() throws(TrialFailure) -> TrialKeys? { nil }
        func biometricKeyProblem() -> BiometricKeyProblem { .off }

        func signBiometricClassic(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        { throw .unavailable }

        func signBiometricQuantum(_ message: Data, step: AuthorizationStep)
            throws(TrialFailure) -> Data
        { throw .unavailable }

        func confirmBiometricKey(reason: String) throws(BiometricKeyError) {}

        func managementClassic(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        { try classic(message, step: step, keys: \.management) }

        func managementQuantum(_ message: Data, step: AuthorizationStep) throws(TrialFailure)
            -> Data
        { try quantum(message, step: step, keys: \.management) }

        private func classic(
            _ message: Data,
            step: AuthorizationStep,
            keys path: WritableKeyPath<State, Keys?>
        ) throws(TrialFailure) -> Data {
            try authorize(step)
            do {
                return try keys(path).classic.signature(for: message).derRepresentation
            } catch {
                throw .unavailable
            }
        }

        private func quantum(
            _ message: Data,
            step: AuthorizationStep,
            keys path: WritableKeyPath<State, Keys?>
        ) throws(TrialFailure) -> Data {
            try authorize(step)
            do {
                return try keys(path).quantum.signature(for: message)
            } catch {
                throw .unavailable
            }
        }

        private static func `public`(_ keys: Keys) -> TrialKeys {
            TrialKeys(
                classic: keys.classic.publicKey.x963Representation,
                quantum: keys.quantum.publicKey.rawRepresentation
            )
        }

        func begin(_ decision: TrialDecisionContext) {
            state.withLock {
                $0.decision = decision
                $0.failure = nil
                $0.retired = false
            }
        }

        func finish() -> ApprovalError? {
            state.withLock {
                $0.decision = nil
                return $0.failure
            }
        }

        func retire() {
            let held = state.withLock {
                $0.retired = true
                return $0.holdAt != nil
            }
            if held { released.signal() }
        }

        private func keys(_ path: WritableKeyPath<State, Keys?>) throws(TrialFailure) -> Keys {
            if let keys = state.withLock({ $0[keyPath: path] }) { return keys }
            do {
                let keys = Keys(
                    classic: P256.Signing.PrivateKey(),
                    quantum: try MLDSA87.PrivateKey()
                )
                state.withLock { $0[keyPath: path] = keys }
                return keys
            } catch {
                throw .unavailable
            }
        }

        private func authorize(_ step: AuthorizationStep) throws(TrialFailure) {
            let outcome: Result<TrialDecisionContext?, TrialFailure> = state.withLock {
                if $0.retired || ($0.decision != nil && $0.cancelAt == step.position) {
                    if $0.failure == nil { $0.failure = .cancelled }
                    return .failure(.cancelled)
                }
                return .success($0.decision)
            }
            let decision = try outcome.get()
            decision?.steps.yield(step)
            let holds = state.withLock { $0.decision != nil && $0.holdAt == step.position }
            guard holds else { return }
            released.wait()
            state.withLock { if $0.failure == nil { $0.failure = .cancelled } }
            throw .cancelled
        }
    }
#endif
