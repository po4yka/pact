// SPDX-License-Identifier: MPL-2.0

internal import Darwin
internal import Foundation
public import PactCoreFFI

/// Boot evidence used only to limit local use of the previous recipient key.
public enum DeviceBootClock {
    /// Returns no sample if the system cannot identify this boot. A simulator
    /// can report the boot of its host, which survives a simulator restart.
    public static func read() -> VaultBootTime? {
        guard let uuid = bootID() else { return nil }
        return sample(uuid: uuid, nanos: clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW))
    }

    private static func bootID() -> [UInt8]? {
        #if targetEnvironment(simulator)
            return nil
        #else
            var uuid = [UInt8](repeating: 0, count: 37)
            var size = uuid.count
            guard unsafe sysctlbyname("kern.bootsessionuuid", &uuid, &size, nil, 0) == 0,
                size == uuid.count
            else { return nil }
            return uuid
        #endif
    }

    static func sample(uuid: [UInt8], nanos: UInt64) -> VaultBootTime? {
        guard uuid.count == 37, uuid.last == 0,
            let text = String(validating: uuid.dropLast(), as: UTF8.self),
            let id = UUID(uuidString: text), text.uppercased() == id.uuidString,
            id.uuid.6 & 0xf0 == 0x40, id.uuid.8 & 0xc0 == 0x80,
            nanos > 0
        else { return nil }
        return VaultBootTime(bootID: id.uuidString, elapsedMillis: nanos / 1_000_000)
    }
}
