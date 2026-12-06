// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import Testing

@testable import PactPlatform

struct DeviceBootClockTests {
    private let id = UUID().uuidString

    @Test
    func normalizesTheBootIdAndConvertsWholeMilliseconds() throws {
        let sample = try #require(
            DeviceBootClock.sample(uuid: Array(id.lowercased().utf8) + [0], nanos: 999_999_999)
        )
        #expect(sample.bootID == id)
        #expect(sample.elapsedMillis == 999)
    }

    @Test
    func rejectsMissingOrMalformedEvidence() {
        let uuid = Array(id.utf8) + [0]
        let zero = Array("00000000-0000-0000-0000-000000000000".utf8) + [0]
        let malformed = [UInt8(255)] + Array(uuid.dropFirst())
        for bad in [[], Array(id.utf8), uuid + [0], zero, malformed] {
            #expect(DeviceBootClock.sample(uuid: bad, nanos: 10) == nil)
        }
        #expect(DeviceBootClock.sample(uuid: uuid, nanos: 0) == nil)
    }

    #if targetEnvironment(simulator)
        @Test
        func simulatorDoesNotUseTheHostBoot() {
            #expect(DeviceBootClock.read() == nil)
        }
    #endif
}
