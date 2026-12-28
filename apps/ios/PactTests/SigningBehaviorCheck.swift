// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation
import PactCoreFFI
import PactPlatform
import Testing

/// Case B5 of docs/DEVICE-TEST-PLAN.md: how the Secure Enclave signs with ML-DSA-87, and which
/// identifier this boot has. tools/compatibility/signature-backends verifies the printed
/// signatures. A refusal of the context is a result: the test prints it and passes.
nonisolated struct SigningBehaviorCheck {
    @Test(.enabled(if: ProcessInfo.processInfo.environment["PACT_SIGNING_CHECK"] != nil))
    @concurrent
    func signingBehavior() async throws {
        say("system: \(ProcessInfo.processInfo.operatingSystemVersionString)")
        if let boot = DeviceBootClock.read() {
            say("boot: \(boot.bootID), \(boot.elapsedMillis / 1000) s")
        } else {
            say("boot: not available")
        }
        try #require(SecureEnclave.isAvailable, "No Secure Enclave. Use a physical iPhone.")
        let key = try SecureEnclave.MLDSA87.PrivateKey()
        let first = try key.signature(for: message)
        let second = try key.signature(for: message)
        say("two signatures differ: \(first != second)")
        say("vector key \(hex(key.publicKey.rawRepresentation))")
        say("vector 1 valid - \(hex(message)) \(hex(first))")
        say("vector 2 valid - \(hex(message)) \(hex(second))")
        do {
            let signature = try key.signature(for: message, context: context)
            say("context: ACCEPTED")
            say("vector 3 valid \(hex(context)) \(hex(message)) \(hex(signature))")
        } catch {
            say("context: REFUSED, \(String(reflecting: error))")
        }
    }

    private func say(_ line: String) {
        print("PACT-CHECK \(line)")
    }

    private func hex(_ data: Data) -> String {
        data.map { ($0 < 16 ? "0" : "") + String($0, radix: 16) }.joined()
    }
}

nonisolated private let message = Data("Pact stage B5".utf8)
nonisolated private let context = Data("Pact-Sign-1".utf8)
