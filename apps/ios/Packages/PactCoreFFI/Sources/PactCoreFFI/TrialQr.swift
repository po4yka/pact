// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation

    /// Candidate of ADR-038. The kind of one transfer of the animated QR
    /// transport. A reader of one kind ignores the parts of another kind.
    public enum TrialQrKind: Sendable, Equatable {
        /// The unsigned items of a pairing in person: its codes 1 and 2.
        case offer
        /// The signed messages of a pairing in person: its codes 3, 4 and 5.
        case confirmation
        /// A request capsule.
        case capsule
        /// The answer to a request.
        case reply
        /// A signed emergency copy with its device card.
        case emergency
    }

    /// Candidate of ADR-038. The progress of one QR reader.
    public struct TrialQrProgress: Sendable, Equatable {
        /// The fragments that the reader has, received or rebuilt.
        public let read: Int
        /// The number of fragments of the message. 0 before the first part.
        public let total: Int
        /// True when the reader can give the message.
        public let complete: Bool

        /// Creates a progress value.
        public init(read: Int, total: Int, complete: Bool) {
            self.read = read
            self.total = total
            self.complete = complete
        }
    }

    /// Candidate of ADR-038. The parts of one message for an animated QR
    /// code. Show the parts in a cycle: each call gives the next part.
    public protocol TrialQrParts: AnyObject, Sendable {
        /// The number of fragments of the message.
        var total: Int { get }
        /// The text of the next part, in upper case for the alphanumeric
        /// mode of a QR code.
        func next() throws(TrialFailure) -> String
    }

    /// Candidate of ADR-038. Reads the parts of one message of one kind.
    ///
    /// The reader ignores a text that is not a part of its kind, a part of
    /// another transfer, and a part after the end: ``receive(_:)`` then
    /// gives `nil`. It keeps its parts after each of them, except after a
    /// last part that gives a wrong message: then it drops all parts, and
    /// ``progress()`` shows it.
    public protocol TrialQrReader: AnyObject, Sendable {
        /// Reads one scanned text. `nil` when the reader ignored it.
        func receive(_ text: String) throws(TrialFailure) -> TrialQrProgress?
        /// The progress now.
        func progress() throws(TrialFailure) -> TrialQrProgress
        /// The message when the reader has all of it, else `nil`.
        func message() throws(TrialFailure) -> Data?
        /// Drops all parts, so that the scan starts again.
        func reset() throws(TrialFailure)
    }

    /// Candidate of ADR-038. Makes the parts and the readers of the QR
    /// transport of the Rust core.
    public enum TrialQr {
        /// The parts of `bytes`. Fails with ``TrialFailure/rejected`` for no
        /// bytes or for more than 68 KiB.
        public static func parts(
            _ kind: TrialQrKind,
            bytes: Data
        ) throws(TrialFailure) -> any TrialQrParts {
            #if canImport(PactTrialRustFFI)
                try RustTrialQrParts(kind: kind, bytes: bytes)
            #else
                throw .unavailable
            #endif
        }

        /// A reader for one message of `kind`.
        public static func reader(_ kind: TrialQrKind) throws(TrialFailure) -> any TrialQrReader {
            #if canImport(PactTrialRustFFI)
                RustTrialQrReader(kind: kind)
            #else
                throw .unavailable
            #endif
        }
    }
#endif
