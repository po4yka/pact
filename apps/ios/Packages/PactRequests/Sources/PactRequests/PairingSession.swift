// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// One comparison code of the pairing (docs/DESIGN.md §5.4).
public nonisolated struct PairingCode: Sendable, Equatable {
    /// The number of this code, from 1.
    public let position: Int
    /// The number of codes.
    public let total: Int
    /// The groups of characters that the two people compare, row by row.
    public let groups: [String]
    /// The device name of the other phone, from its offer.
    public let deviceName: String

    /// Creates a code.
    public init(position: Int, total: Int, groups: [String], deviceName: String) {
        self.position = position
        self.total = total
        self.groups = groups
        self.deviceName = deviceName
    }
}

/// Why a call of the pairing failed. Each failure closes the exchange of
/// the core, and the pairing starts again from the beginning.
public nonisolated enum PairingFailure: Error, Sendable, Equatable {
    /// The core did not accept the scanned message.
    case rejected
    /// The store cannot confirm whether the device was added.
    case outcomeUnknown
    /// Any other failure.
    case failure
}

/// The message of one exchange of the pairing.
public nonisolated enum PairingMessage: Sendable, Equatable {
    /// The first exchange.
    case offer
    /// The second exchange.
    case introduction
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

/// The pairing calls of the session behind the inbox (ADR-038). The core
/// takes each protocol decision; the pairing flow only orders the steps.
public protocol PairingSession: AnyObject, Sendable {
    /// The normal form of a device name, or `nil` when the core does not accept the name.
    func normalizedDeviceName(_ raw: String) -> String?
    /// The first pairing message of this device. The first offer of a device saves `deviceName` in
    /// its card. A later offer has the saved name. `nil` is the name that the session has.
    func offer(deviceName: String?) async throws(PairingFailure) -> Data
    /// Reads the offer of the peer and gives the first code.
    func compare(peer: Data) async throws(PairingFailure) -> PairingCode
    /// The second pairing message of this device.
    func introduce() async throws(PairingFailure) -> Data
    /// Reads the introduction of the peer and gives the second code.
    func inspect(introduction: Data) async throws(PairingFailure) -> PairingCode
    /// Saves the contact on this device, after the user confirmed both codes.
    func pair() async throws(PairingFailure)
    /// The QR parts of `bytes`.
    func qrParts(_ message: PairingMessage, bytes: Data) throws(PairingFailure) -> any QrParts
    /// A QR reader for one message.
    func qrReader(_ message: PairingMessage) throws(PairingFailure) -> any QrReader
    /// Ends the session at once: the core drops the exchange and its keys.
    func lock()
}
