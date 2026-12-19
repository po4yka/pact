// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI

    /// A single-use stream. The QR secret never travels over the GATT link.
    struct NearbyStream: CustomStringConvertible, CustomDebugStringConvertible {
        nonisolated var description: String { "NearbyStream" }
        nonisolated var debugDescription: String { description }

        enum Failure: Error { case invalid }

        static let finish = Data(repeating: 255, count: 4)
        let service: String
        private let key: String
        let outbound: Data?
        private(set) var position = 0
        private var receiver = TrialRadio()

        var code: String { "pact-ble1:" + (outbound == nil ? "r:" : "s:") + key }
        var complete: Bool { outbound.map { position == $0.count } ?? receiver.complete }

        init(key: String, file: Data?) throws {
            service = try TrialRadio.service(key: key)
            self.key = key
            outbound = try file.map { try TrialRadio.seal($0, key: key) }
        }

        static func scan(_ code: String, sending: Bool) throws -> String {
            let prefix = sending ? "pact-ble1:r:" : "pact-ble1:s:"
            guard code.utf8.count == prefix.utf8.count + 64, code.hasPrefix(prefix) else {
                throw Failure.invalid
            }
            let key = code.dropFirst(prefix.count)
            guard key.utf8.allSatisfy({ (48...57).contains($0) || (97...102).contains($0) }) else {
                throw Failure.invalid
            }
            return String(key)
        }

        var cursor: Data {
            Data([24, 16, 8, 0].map { UInt8(truncatingIfNeeded: position >> $0) })
        }

        mutating func next(limit: Int) throws -> Data {
            guard let outbound, !complete, limit > 8 else { throw Failure.invalid }
            let frame = try TrialRadio.frame(outbound, offset: position, limit: min(limit, 188))
            position += frame.count - 8
            return frame
        }

        mutating func append(_ frame: Data) throws {
            guard outbound == nil, !complete else { throw Failure.invalid }
            try receiver.append(frame)
            position = receiver.partial.count
        }

        func result() throws -> Data? {
            guard complete else { throw Failure.invalid }
            if outbound != nil { return nil }
            return try receiver.open(key: key)
        }
    }
#endif
