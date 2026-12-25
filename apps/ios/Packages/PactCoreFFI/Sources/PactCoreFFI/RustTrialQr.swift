// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Foundation
    internal import PactTrialBindings

    /// The parts of the QR transport of the Rust core for one message.
    final class RustTrialQrParts: TrialQrParts {
        private let encoder: TrialQrEncoder
        let total: Int

        init(kind: TrialQrKind, bytes: Data) throws(TrialFailure) {
            do {
                encoder = try TrialQrEncoder(
                    kind: PactTrialBindings.TrialQrKind(kind),
                    bytes: bytes
                )
            } catch {
                throw TrialFailure(error)
            }
            total = Int(encoder.total())
        }

        func next() throws(TrialFailure) -> String {
            do {
                return try encoder.nextPart()
            } catch {
                throw TrialFailure(error)
            }
        }
    }

    /// The reader of the QR transport of the Rust core.
    final class RustTrialQrReader: TrialQrReader {
        private let decoder: TrialQrDecoder

        init(kind: TrialQrKind) {
            decoder = TrialQrDecoder(kind: PactTrialBindings.TrialQrKind(kind))
        }

        func receive(_ text: String) throws(TrialFailure) -> TrialQrProgress? {
            do {
                return TrialQrProgress(try decoder.receive(text: text))
            } catch TrialError.Rejected, TrialError.Stale {
                return nil
            } catch {
                throw TrialFailure(error)
            }
        }

        func progress() throws(TrialFailure) -> TrialQrProgress {
            do {
                return TrialQrProgress(try decoder.progress())
            } catch {
                throw TrialFailure(error)
            }
        }

        func message() throws(TrialFailure) -> Data? {
            do {
                return try decoder.message()
            } catch {
                throw TrialFailure(error)
            }
        }

        func reset() throws(TrialFailure) {
            do {
                try decoder.reset()
            } catch {
                throw TrialFailure(error)
            }
        }
    }

    extension PactTrialBindings.TrialQrKind {
        init(_ kind: PactCoreFFI.TrialQrKind) {
            switch kind {
            case .offer: self = .offer
            case .confirmation: self = .confirmation
            case .capsule: self = .capsule
            case .reply: self = .reply
            case .emergency: self = .emergency
            }
        }
    }

    extension PactCoreFFI.TrialQrProgress {
        init(_ progress: PactTrialBindings.TrialQrProgress) {
            self.init(
                read: Int(progress.read),
                total: Int(progress.total),
                complete: progress.complete
            )
        }
    }
#endif
