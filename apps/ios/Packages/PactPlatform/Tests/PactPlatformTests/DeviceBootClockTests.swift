// SPDX-License-Identifier: MPL-2.0

import Darwin
import Dispatch
import Synchronization
import Testing

@testable import PactPlatform

struct DeviceBootClockTests {
    private let name = "/pact-\(UInt32.random(in: 0...UInt32.max))"

    @Test
    func allReadersGetTheNumberOfTheFirstReader() {
        defer { unsafe shm_unlink(name) }
        let ids = Mutex<[String?]>([])
        DispatchQueue.concurrentPerform(iterations: 64) { _ in
            let id = DeviceBootClock.bootID(memory: name)
            ids.withLock { $0.append(id) }
        }
        let seen = Set(ids.withLock { $0 })
        #expect(seen.count == 1 && !seen.contains(nil))
    }

    /// The test removes the memory, because it cannot restart the system.
    @Test
    func newMemoryGetsANewNumber() {
        defer { unsafe shm_unlink(name) }
        let first = DeviceBootClock.bootID(memory: name)
        unsafe shm_unlink(name)
        #expect(first != nil)
        #expect(DeviceBootClock.bootID(memory: name) != first)
    }

    @Test
    func aRefusedNameGivesNoIdentifier() {
        #expect(DeviceBootClock.bootID(memory: "/" + String(repeating: "x", count: 64)) == nil)
    }

    #if targetEnvironment(simulator)
        @Test
        func simulatorDoesNotUseTheHostBoot() {
            #expect(DeviceBootClock.read() == nil)
        }
    #endif
}
