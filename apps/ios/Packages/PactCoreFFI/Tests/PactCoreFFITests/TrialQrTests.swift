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
            let other = try TrialQr.parts(.confirmation, bytes: bytes)
            #expect(try reader.receive(other.next()) == nil)
            #expect(try reader.message() == nil)
        }

        @Test func aRequestAndReplyUseDifferentFrameTypes() throws {
            for kind in [TrialQrKind.capsule, .reply] {
                let parts = try TrialQr.parts(kind, bytes: bytes)
                let reader = try TrialQr.reader(kind)
                let wrong = try TrialQr.reader(kind == .capsule ? .reply : .capsule)
                for _ in 0..<parts.total {
                    let frame = try parts.next()
                    #expect(try wrong.receive(frame) == nil)
                    _ = try reader.receive(frame)
                }
                #expect(try reader.message() == bytes)
                #expect(try wrong.message() == nil)
            }
        }

        @Test func resetDropsTheParts() throws {
            let parts = try TrialQr.parts(.offer, bytes: bytes)
            let reader = try TrialQr.reader(.offer)
            _ = try reader.receive(parts.next())
            #expect(try reader.progress().read == 1)
            try reader.reset()
            #expect(try reader.progress().read == 0)
        }

        @Test func theDeviceNameGetsTheNormalFormOfTheCore() {
            #expect(TrialDeviceName.normalized("  Anna's   iPhone ") == "Anna's iPhone")
            #expect(TrialDeviceName.normalized("Anna\u{200B}") == nil)
            #expect(TrialDeviceName.normalized("Line\u{0007}") == nil)
            let long = String(repeating: "я", count: 40)
            let cut = TrialDeviceName.normalized(long)
            #expect(cut.map { $0.utf8.count <= 64 } == true)
        }

        /// U+2800 BRAILLE PATTERN BLANK and the Hangul filler show as empty
        /// space, so the core gives no name, as for white space.
        @Test(arguments: ["\u{2800}", " \u{2800}\u{2800} ", "\u{3164}", "\u{200C}\u{200D}"])
        func aNameThatShowsAsEmptySpaceIsBlank(_ blank: String) {
            #expect(TrialDeviceName.normalized(blank) == nil)
        }

        @Test func noBytesAreRejected() {
            #expect(throws: TrialFailure.rejected) {
                _ = try TrialQr.parts(.capsule, bytes: Data())
            }
        }
    }
#endif
