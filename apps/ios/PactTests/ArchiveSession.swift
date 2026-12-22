// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Synchronization

    @testable import PactCoreFFI
    @testable import PactRequests

    /// An open journal that answers only the archive operations. `hold()` stops the next one until
    /// `release()`, for at most 10 seconds.
    nonisolated final class ArchiveSession: JournalSession {
        static let key = String(repeating: "0123456789abcdef", count: 4)

        private let hasIdentity: Bool
        private let held = Mutex(false)
        private let checks = Mutex(0)

        init(hasIdentity: Bool) { self.hasIdentity = hasIdentity }

        func hold() { held.withLock { $0 = true } }
        func release() { held.withLock { $0 = false } }
        var fileChecks: Int { checks.withLock { $0 } }

        func perform(_ action: JournalAction, reason: String) async throws -> JournalSnapshot {
            JournalSnapshot(
                contacts: [],
                hasIdentity: hasIdentity,
                records: [],
                selected: nil,
                pausedRelationship: nil,
                recoveryTasks: [],
                revocation: nil,
                revocationPreview: nil
            )
        }

        func portable(
            _ action: PortableAction,
            deviceName: String?,
            reason: String
        ) async throws -> PortableResult {
            if case .checkLostDevice = action { checks.withLock { $0 += 1 } }
            for _ in 0..<2_000 where held.withLock({ $0 }) {
                try await Task.sleep(for: .milliseconds(5))
            }
            if held.withLock({ $0 }) { throw CancellationError() }
            return switch action {
            case .export: .archive(file: Data([1]), key: Self.key)
            case .circle: .circle([])
            case .trustHistory: .trustHistory([])
            case .checkLostDevice: .checkedLostDevice(true)
            case .recovered, .restore, .clear:
                .recovered(
                    ArchivedData(replacement: nil, contacts: [], history: [], haptics: nil)
                )
            default: .pendingCount(0)
            }
        }

        func unlock(reason: String) async throws {}
        func lock() {}
        func normalizedDeviceName(_ raw: String) -> String? { raw }
        func hasContact() async -> Bool { false }
        func offer(deviceName: String?) async throws(PairingFailure) -> Data { Data() }
        func compare(peer: Data) async throws(PairingFailure) -> PairingCode {
            throw PairingFailure.failure
        }
        func introduce() async throws(PairingFailure) -> Data { Data() }
        func inspect(introduction: Data) async throws(PairingFailure) -> PairingCode {
            throw PairingFailure.failure
        }
        func pair() async throws(PairingFailure) {}
        func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts {
            throw PairingFailure.failure
        }
        func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader {
            throw PairingFailure.failure
        }
        func request() async throws(RequestFailure) -> Data { throw RequestFailure() }
        func review(capsule: Data) async throws(RequestFailure) -> ApprovalReview {
            throw RequestFailure()
        }
        func accept(reply: Data) async throws(RequestFailure) -> ApprovalOutcome {
            throw RequestFailure()
        }
        func decide(
            _ review: ApprovalReview,
            decision: ApprovalDecision,
            reason: @Sendable (AuthorizationStep) -> String,
            progress: nonisolated(nonsending) @Sendable (AuthorizationStep) async -> Void
        ) async throws(ApprovalError) -> Data { throw .unavailable }
        func preview(_ draft: PaymentDraft) async throws(RequestFailure) -> PaymentClaimText {
            throw RequestFailure()
        }
        func requestDeferred(_ payment: PaymentDraft?) async throws(RequestFailure) -> Data {
            throw RequestFailure()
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
    }
#endif
