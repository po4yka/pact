// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import Testing

    @testable import PactRequests

    @MainActor @Suite(.enabled(if: TrialEngines.isCompiled, "Needs the trial XCFramework"))
    struct NearbyStreamTests {
        @Test func qrBindsDirectionAndUsesCanonicalKey() throws {
            let key = try TrialRadio.key()
            let receiver = try NearbyStream(key: key, file: nil)
            let second = try NearbyStream(key: TrialRadio.key(), file: nil)
            #expect(receiver.service != second.service)
            #expect(UUID(uuidString: receiver.service) != nil)
            #expect(try TrialRadio.service(key: key) == receiver.service)
            #expect(try NearbyStream.scan(receiver.code, sending: true) == key)
            #expect(try NearbyStream.scan("pact-ble1:s:" + key, sending: false) == key)
            for invalid in [
                "pact-ble1:s:" + key, "pact-ble1:r:" + String(repeating: "B", count: 64),
                receiver.code + "\n", String(receiver.code.dropLast()), "pact-ble2:r:" + key,
            ] {
                #expect(throws: NearbyStream.Failure.self) {
                    try NearbyStream.scan(invalid, sending: true)
                }
            }
        }

        @Test func diagnosticsDoNotIncludeTheInvitation() throws {
            let key = String(repeating: "a", count: 64)
            let radio = NearbyConnection()
            let stream = try NearbyStream(key: key, file: nil)
            radio.stream = stream
            radio.show()
            #expect(!String(describing: stream).contains(key))
            #expect(!String(reflecting: stream).contains(key))
            #expect(!String(reflecting: radio.state).contains(key))
        }

        @Test func invalidRequestConsumesOnlyTheCurrentPeersInvitation() throws {
            let radio = NearbyConnection()
            let peer = UUID()
            var stream = try NearbyStream(key: TrialRadio.key(), file: nil)
            let frame = try TrialRadio.frame(Data(repeating: 5, count: 90), offset: 0, limit: 20)
            try stream.append(frame)
            radio.stream = stream
            radio.connected()
            radio.recipient = peer
            radio.rejectRequest(from: UUID())
            #expect(radio.state == .transferring)
            #expect(radio.stream?.position == 12)
            radio.rejectRequest(from: peer)
            #expect(radio.state == .failed)
            #expect(radio.stream == nil)
            #expect(radio.recipient == nil)
        }

        @Test func droppedFrameCannotAdvanceCursorOrFinish() throws {
            let key = try TrialRadio.key()
            var receiver = try NearbyStream(key: key, file: nil)
            let bytes = Data(repeating: 5, count: 450)
            let first = try TrialRadio.frame(bytes, offset: 0, limit: 20)
            let later = try TrialRadio.frame(bytes, offset: 270, limit: 188)
            #expect(throws: (any Error).self) { try receiver.append(later) }
            #expect(receiver.cursor == Data([0, 0, 0, 0]))
            try receiver.append(first)
            #expect(receiver.cursor == Data([0, 0, 0, 12]))
            #expect(throws: (any Error).self) { try receiver.append(first) }
            #expect(throws: (any Error).self) { try receiver.result() }
            try receiver.append(TrialRadio.frame(bytes, offset: 12, limit: 188))
            try receiver.append(TrialRadio.frame(bytes, offset: 192, limit: 86))
            #expect(receiver.cursor == Data([0, 0, 1, 14]))
            try receiver.append(later)
            #expect(receiver.complete)
            #expect(throws: (any Error).self) { try receiver.result() }
            #expect(throws: (any Error).self) { try receiver.append(first) }
        }
    }
#endif
