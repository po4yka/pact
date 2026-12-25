// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Foundation
    internal import PactTrialBindings
    internal import Synchronization

    /// The journal of a session that nothing keeps after its end.
    final class MemoryJournal: TrialJournal {
        private let state = Mutex(Data())
        private let boot = UUID().uuidString

        func load() throws -> Data { state.withLock { $0 } }

        func commit(expected: Data, next: Data) throws {
            try state.withLock {
                guard $0 == expected else { throw TrialFailure.stale }
                $0 = next
            }
        }

        func bootID() -> String { boot }
        func close() {}
    }

    final class JournalBridge: TrialStore {
        private let journal: any TrialJournal

        init(_ journal: any TrialJournal) {
            self.journal = journal
        }

        func load() throws -> Data {
            do { return try journal.load() } catch { throw TrialError.Unavailable }
        }

        func commit(expected: Data, next: Data) throws {
            do {
                try journal.commit(expected: expected, next: next)
            } catch let failure as TrialFailure {
                throw TrialError(failure)
            } catch {
                throw TrialError.OutcomeUnknown
            }
        }

        func bootId() throws -> String { journal.bootID() }
    }

    final class ManagementBridge: TrialManagement {
        private let signer: any TrialManagementSigner

        init(_ signer: any TrialManagementSigner) {
            self.signer = signer
        }

        func signManagementClassic(message: Data, step: TrialStep) throws -> Data {
            do { return try signer.managementClassic(message, step: AuthorizationStep(step)) } catch
            { throw TrialError(error) }
        }

        func signManagementQuantum(message: Data, step: TrialStep) throws -> Data {
            do { return try signer.managementQuantum(message, step: AuthorizationStep(step)) } catch
            { throw TrialError(error) }
        }
    }
#endif
