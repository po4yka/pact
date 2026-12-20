// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    public import Foundation
    #if canImport(PactTrialRustFFI)
        internal import PactTrialBindings
    #endif

    /// A self-revocation checked against the enclosed device card.
    public struct EmergencyRecord: Sendable {
        /// Compare this ID with the original paper copy before distribution.
        public let fingerprint: String
        /// Transfer this event only after explicit consent.
        public let event: Data

        /// The paper set does not need a local identity or a saved contact.
        public init(_ bytes: Data) throws {
            #if canImport(PactTrialRustFFI)
                let value = try trialReadEmergency(bytes: bytes)
                fingerprint = value.deviceId
                event = value.event
            #else
                throw TrialFailure.unavailable
            #endif
        }
    }

    /// A carrier hands these bytes to the selected exchange for verification.
    public struct TrialTransfer: Sendable {
        /// The original capsule or revocation.
        public let packet: Data
        /// True for an open device revocation.
        public let revocation: Bool

        /// Reads a bounded file. This step grants no trust.
        public init(file: Data) throws {
            #if canImport(PactTrialRustFFI)
                let parsed = try trialReadFile(file: file)
                packet = parsed.packet
                revocation = parsed.revocation
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// Serializes a message the core has already committed.
        public static func file(_ packet: Data, revocation: Bool) throws -> Data {
            #if canImport(PactTrialRustFFI)
                try trialFile(packet: packet, revocation: revocation)
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// Checks archive framing before a prompt for the recovery key.
        public static func checkArchive(_ file: Data) throws {
            #if canImport(PactTrialRustFFI)
                try trialCheckArchive(file: file)
            #else
                throw TrialFailure.unavailable
            #endif
        }
    }

    /// One foreground transfer, bound to a fresh QR value.
    public struct TrialRadio: Sendable {
        /// The bytes received in sequence, before authentication.
        public private(set) var partial = Data()
        /// Total length from the first accepted frame.
        public private(set) var total: UInt32 = 0
        /// Assembly is complete. The envelope still needs verification.
        public private(set) var complete = false

        /// Starts an empty receiver.
        public init() {}

        /// Adds one frame, or fails when its header does not match this receiver.
        public mutating func append(_ frame: Data) throws {
            #if canImport(PactTrialRustFFI)
                let progress = try trialRadioAppend(partial: partial, frame: frame, total: total)
                partial = progress.partial
                total = progress.total
                complete = progress.complete
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// Creates a new QR secret.
        public static func key() throws -> String {
            #if canImport(PactTrialRustFFI)
                try trialRadioKey()
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// The invitation selects one temporary service for discovery.
        public static func service(key: String) throws -> String {
            #if canImport(PactTrialRustFFI)
                try trialRadioService(key: key)
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// Authenticates an incoming envelope against the scanned code.
        public func open(key: String) throws -> Data {
            #if canImport(PactTrialRustFFI)
                guard complete else { throw TrialFailure.rejected }
                return try trialRadioOpen(key: key, sealed: partial)
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// Binds a Pact file to this transfer.
        public static func seal(_ file: Data, key: String) throws -> Data {
            #if canImport(PactTrialRustFFI)
                try trialRadioSeal(key: key, file: file)
            #else
                throw TrialFailure.unavailable
            #endif
        }

        /// Gets the next frame for this connection's maximum payload.
        public static func frame(_ sealed: Data, offset: Int, limit: Int) throws -> Data {
            #if canImport(PactTrialRustFFI)
                guard let start = UInt32(exactly: offset), let size = UInt32(exactly: limit) else {
                    throw TrialFailure.rejected
                }
                return try trialRadioFrame(sealed: sealed, offset: start, limit: size)
            #else
                throw TrialFailure.unavailable
            #endif
        }
    }
#endif
