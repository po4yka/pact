// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Testing

    @testable import PactCoreFFI

    /// The Swift wrappers of the QR transport of the core.
    @Suite(.enabled(if: TrialEngines.isCompiled))
    struct TrialQrTests {
        private let bytes = Data((0..<1_100).map { UInt8(truncatingIfNeeded: $0 * 7) })

        @Test func thePartsOfAMessageGiveTheMessageBack() throws {
            let parts = try TrialQr.parts(.offer, bytes: bytes)
            let reader = try TrialQr.reader(.offer)
            #expect(parts.total > 1)
            #expect(try reader.progress() == TrialQrProgress(read: 0, total: 0, complete: false))
            var message: Data?
            for _ in 0..<(4 * parts.total) where message == nil {
                let text = try parts.next()
                #expect(text == text.uppercased())
                let progress = try #require(try reader.receive(text))
                #expect(progress.total == parts.total)
                message = try reader.message()
            }
            #expect(message == bytes)
        }

        @Test func theReaderIgnoresTextsThatAreNotItsParts() throws {
            let reader = try TrialQr.reader(.offer)
            #expect(try reader.receive("NOT A PACT CODE") == nil)
            let other = try TrialQr.parts(.introduction, bytes: bytes)
            #expect(try reader.receive(other.next()) == nil)
            #expect(try reader.message() == nil)
        }

        @Test func resetDropsTheParts() throws {
            let parts = try TrialQr.parts(.offer, bytes: bytes)
            let reader = try TrialQr.reader(.offer)
            _ = try reader.receive(parts.next())
            #expect(try reader.progress().read == 1)
            try reader.reset()
            #expect(try reader.progress().read == 0)
        }

        @Test func noBytesAreRejected() {
            #expect(throws: TrialFailure.rejected) {
                _ = try TrialQr.parts(.capsule, bytes: Data())
            }
        }
    }
#endif
