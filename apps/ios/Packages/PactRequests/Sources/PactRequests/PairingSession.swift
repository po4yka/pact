// SPDX-License-Identifier: MPL-2.0

public import Foundation
public import PactCoreFFI

/// Why a call of the pairing failed. Each failure closes the exchange of
/// the core. The journal keeps the last step, so the pairing can continue.
public nonisolated enum PairingFailure: Error, Sendable, Equatable {
    /// The core did not accept the scanned message.
    case rejected
    /// The core has no space for one more contact or link.
    case unavailable
    /// The user cancelled a system prompt.
    case cancelled
    /// The biometric key of this phone stopped, so no pairing started (ADR-054).
    case biometricKeyEnded
    /// The check of the biometric key before a pairing did not pass, so no pairing started.
    case biometricCheckFailed
    /// Too many attempts locked the biometrics, so no pairing started.
    case biometricKeyLocked
    /// Pact cannot use Face ID or Touch ID now, so no pairing started.
    case biometricKeyBlocked
    /// The biometric key cannot be read and the reason is not known, so no pairing started.
    case biometricKeyUnreadable
    /// The store cannot confirm whether the device was added.
    case outcomeUnknown
    /// Any other failure.
    case failure
}

/// The kind of a code of the pairing.
public nonisolated enum PairingMessage: Sendable, Equatable {
    /// The unsigned items of a phone: the codes 1 and 2.
    case offer
    /// The signed messages: the codes 3, 4 and 5.
    case confirmation

    /// The kind of the code with this number, from 1.
    public init(code: Int) { self = code > 2 ? .confirmation : .offer }
}

/// The progress of one QR reader.
public nonisolated struct QrProgress: Sendable, Equatable {
    /// The fragments that the reader has.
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

/// The parts of one message for an animated QR code. Each call of
/// ``next()`` gives the next part of the cycle.
public protocol QrParts: AnyObject, Sendable {
    /// Gives the text of the next part.
    func next() throws(PairingFailure) -> String
}

/// Reads the parts of one message. It ignores a text that is not a part of
/// its message: ``receive(_:)`` then gives `nil`. After a last part that
/// gives a wrong message it drops all its parts, and ``progress()`` shows
/// it.
public protocol QrReader: AnyObject, Sendable {
    /// Reads one scanned text. `nil` when the reader ignored it.
    func receive(_ text: String) throws(PairingFailure) -> QrProgress?
    /// The progress now.
    func progress() throws(PairingFailure) -> QrProgress
    /// The message when the reader has all of it, else `nil`.
    func message() throws(PairingFailure) -> Data?
    /// Drops all parts, so that the scan starts again.
    func reset() throws(PairingFailure)
}

/// The calls of a pairing in person (ADR-049) in the session behind the inbox.
/// The core takes each protocol decision; the pairing flow only shows the step
/// that the core saved.
public protocol PairingSession: AnyObject, Sendable {
    /// The normal form of a device name, or `nil` when the core does not accept the name.
    func normalizedDeviceName(_ raw: String) -> String?
    /// The saved step of an unfinished pairing, or `nil`. It can unlock the journal first.
    func currentPairing() async throws(PairingFailure) -> PairingProgress?
    /// Starts a pairing. The first pairing of a device saves `deviceName` in its card. A later
    /// one has the saved name. `nil` is the name that the session has.
    func startPairing(deviceName: String?, choice: PairingChoice) async throws(PairingFailure)
        -> PairingProgress
    /// Joins a pairing with the first code of the other phone.
    func joinPairing(deviceName: String?, choice: PairingChoice, packet: Data)
        async throws(PairingFailure) -> PairingProgress
    /// Reads the next code of the other phone.
    func receivePairing(_ packet: Data) async throws(PairingFailure) -> PairingProgress
    /// Signs the messages of this step, after the user confirmed it.
    func confirmPairing(reason: String) async throws(PairingFailure) -> PairingProgress
    /// Drops an unfinished pairing, or the last code of a finished one.
    func closePairing() async throws(PairingFailure)
    /// The QR parts of `bytes`.
    func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts
    /// A QR reader for one message.
    func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader
    /// Ends the session at once: the core drops the exchange and its keys.
    func lock()
}
