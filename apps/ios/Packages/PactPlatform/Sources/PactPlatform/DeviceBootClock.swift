// SPDX-License-Identifier: MPL-2.0

internal import Darwin
public import PactCoreFFI
internal import PactPosix
internal import Synchronization

/// Boot evidence used only to limit local use of the previous recipient key.
public enum DeviceBootClock {
    #if targetEnvironment(simulator)
        /// A simulator gets the memory of its host, which survives a simulator restart.
        private static let memory: String? = nil
    #else
        /// The sandbox accepts only a name that starts with the App Group of the app.
        private static let memory: String? = "group.dev.po4yka.pact/boot"
    #endif

    /// Returns no sample on a simulator, or if the system refuses the shared memory.
    public static func read() -> VaultBootTime? {
        let nanos = clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW)
        guard nanos > 0, let memory, let id = bootID(memory: memory) else { return nil }
        return VaultBootTime(bootID: id, elapsedMillis: nanos / 1_000_000)
    }

    /// Two random numbers that the first reader after a restart puts in POSIX shared memory. The
    /// kernel keeps them until the next restart, also when no process uses them (ADR-055). Only the
    /// first `ftruncate` sets the size, and `mmap` fails while another reader is still in it.
    static func bootID(memory name: String) -> String? {
        let file = unsafe pact_shm_open(name, O_CREAT | O_RDWR, 0o600)
        guard file >= 0 else { return nil }
        defer { close(file) }
        let size = 2 * MemoryLayout<Atomic<UInt64>>.stride
        ftruncate(file, off_t(size))
        for _ in 0..<20 {
            if let map = unsafe mmap(nil, size, PROT_READ | PROT_WRITE, MAP_SHARED, file, 0),
                unsafe map != MAP_FAILED
            {
                defer { unsafe munmap(map, size) }
                let words = unsafe map.bindMemory(to: Atomic<UInt64>.self, capacity: 2)
                return unsafe "\(settle(words[0]))-\(settle(words[1]))"
            }
            usleep(500)
        }
        return nil
    }

    /// New memory holds zero. The first writer wins, and each process then reads its number.
    private static func settle(_ word: borrowing Atomic<UInt64>) -> UInt64 {
        let number = UInt64.random(in: 1...UInt64.max)
        let result = word.compareExchange(expected: 0, desired: number, ordering: .relaxed)
        return result.exchanged ? number : result.original
    }
}
