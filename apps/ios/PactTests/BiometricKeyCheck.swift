// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation
import LocalAuthentication
import Security
import Testing

@testable import PactPlatform

/// Check 1 of ADR-054: does a Secure Enclave key with `biometryCurrentSet` still sign after a
/// change of the biometric set. The steps are in docs/DEVICE-TEST-PLAN.md. A refusal of the system
/// is a result: the test prints it and passes. The values `app-make`, `app-sign` and `app-delete` do
/// the same steps with `BiometricApprovalKey`, the key of the application, in its own Keychain
/// service (ADR-054, platform layers).
nonisolated struct BiometricKeyCheck {
    @Test(.enabled(if: phase != nil))
    @concurrent
    func biometricKeys() async throws {
        let file = URL.applicationSupportDirectory.appending(path: "biometric-check.plist")
        say("system: \(ProcessInfo.processInfo.operatingSystemVersionString)")
        switch phase {
        case "make":
            try make(file)
            try sign(file)
        case "sign": try sign(file)
        case "delete":
            try FileManager.default.removeItem(at: file)
            say("deleted")
        case "app-make":
            try appKey.delete()
            attempt("app make") { try appKey.create().quantum.count }
            appSign()
        case "app-sign": appSign()
        case "app-delete":
            try appKey.delete()
            say("app key deleted")
        default:
            Issue.record("Set PACT_BIOMETRIC_CHECK to make, sign, delete or an app- value")
        }
    }

    private func appSign() {
        attempt("app state before") { try appKey.state() }
        prompted("app p256 sign") { context in
            let signature = try appKey.signClassic(message, reason: "p256", context: context)
            let key = try P256.Signing.PublicKey(x963Representation: appKey.publicKeys().classic)
            return key.isValidSignature(try .init(derRepresentation: signature), for: message)
        }
        prompted("app mldsa87 sign") { context in
            let signature = try appKey.signQuantum(message, reason: "mldsa87", context: context)
            let key = try MLDSA87.PublicKey(rawRepresentation: appKey.publicKeys().quantum)
            return key.isValidSignature(signature, for: message)
        }
        attempt("app state after") { try appKey.state() }
    }

    private func attempt<T>(_ step: String, _ body: () throws -> T) {
        do {
            say("\(step): \(try body())")
        } catch {
            say("\(step): FAILED, \(describe(error))")
        }
    }

    private func make(_ file: URL) throws {
        try? FileManager.default.removeItem(at: file)
        try #require(SecureEnclave.isAvailable, "No Secure Enclave. Use a physical iPhone.")
        let state = domainState()
        if let failure = state.failure { say("biometry policy at make: \(failure)") }
        try #require(state.current != nil, "No biometric is available to this application")
        var error: Unmanaged<CFError>?
        let access = unsafe SecAccessControlCreateWithFlags(
            nil,
            kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
            [.privateKeyUsage, .biometryCurrentSet],
            &error
        )
        let rule = try #require(access)
        let classic = try SecureEnclave.P256.Signing.PrivateKey(accessControl: rule)
        say("p256 make: OK")
        var quantum: Data?
        do {
            quantum = try SecureEnclave.MLDSA87.PrivateKey(accessControl: rule).dataRepresentation
            say("mldsa87 make: OK")
        } catch {
            say("mldsa87 make: REFUSED, \(describe(error))")
        }
        let saved = Saved(
            classic: classic.dataRepresentation,
            quantum: quantum,
            current: state.current,
            deprecated: state.deprecated,
            system: ProcessInfo.processInfo.operatingSystemVersionString
        )
        try FileManager.default.createDirectory(
            at: file.deletingLastPathComponent(),
            withIntermediateDirectories: true
        )
        try PropertyListEncoder().encode(saved).write(to: file, options: .atomic)
    }

    private func sign(_ file: URL) throws {
        let data = try #require(try? Data(contentsOf: file), "No keys. Run make first.")
        let saved = try PropertyListDecoder().decode(Saved.self, from: data)
        say("keys made on: \(saved.system)")
        compare(saved, "before signing")
        prompted("p256 sign") { context in
            let key = try SecureEnclave.P256.Signing.PrivateKey(
                dataRepresentation: saved.classic,
                authenticationContext: context
            )
            let signature = try key.signature(for: message)
            return key.publicKey.isValidSignature(signature, for: message)
        }
        if let handle = saved.quantum {
            prompted("mldsa87 sign") { context in
                let key = try SecureEnclave.MLDSA87.PrivateKey(
                    dataRepresentation: handle,
                    authenticationContext: context
                )
                let signature = try key.signature(for: message)
                return key.publicKey.isValidSignature(signature, for: message)
            }
        } else {
            say("mldsa87 sign: no key, the system refused it at make")
        }
        compare(saved, "after signing")
    }

    /// One prompt for each signature, as for the approval keys.
    private func prompted(_ step: String, _ body: (LAContext) throws -> Bool) {
        let context = LAContext()
        context.localizedReason = step
        do {
            say("\(step): \(try body(context) ? "SIGNED" : "SIGNED, but the signature is invalid")")
        } catch {
            say("\(step): FAILED, \(describe(error))")
        }
    }

    private func compare(_ saved: Saved, _ moment: String) {
        let now = domainState()
        func verdict(_ old: Data?, _ new: Data?) -> String {
            guard let new else { return "not available" }
            return new == old ? "same as at make" : "CHANGED since make"
        }
        say("domain state \(moment): \(verdict(saved.current, now.current))")
        say("evaluatedPolicyDomainState \(moment): \(verdict(saved.deprecated, now.deprecated))")
        if let failure = now.failure { say("biometry policy \(moment): \(failure)") }
    }

    private func domainState() -> DomainState {
        let context = LAContext()
        var error: NSError?
        let usable = unsafe context.canEvaluatePolicy(
            .deviceOwnerAuthenticationWithBiometrics,
            error: &error
        )
        let reader: any DeprecatedDomainState = EvaluatedPolicy()
        return DomainState(
            current: context.domainState.biometry.stateHash,
            deprecated: reader.read(context),
            failure: usable ? nil : error.map { describe($0) }
        )
    }

    private func describe(_ error: any Error) -> String {
        let details = error as NSError
        return "\(String(reflecting: error)) [\(details.domain) \(details.code)]"
    }

    private func say(_ line: String) {
        print("PACT-CHECK \(line)")
    }
}

/// The Keychain item of `BiometricApprovalKey`. No test shows a prompt. The simulator stores such
/// an item only with an enrolled biometric.
nonisolated struct BiometricKeyItemTests {
    private let service = "dev.po4yka.pact.tests.\(UUID().uuidString)"
    private let record = BiometricApprovalKey.Record(
        classic: Data([1]),
        quantum: Data([2]),
        biometrics: Data([3])
    )

    private var key: BiometricApprovalKey { BiometricApprovalKey(service: service) }

    /// The simulator makes Secure Enclave keys only without a biometric rule. Such keys show what
    /// `create` does with an item that is there.
    @Test(.enabled(if: deviceAllows(.deviceOwnerAuthenticationWithBiometrics)))
    func aKeyThatDidNotEndStaysAndItsItemKeepsTheEnd() throws {
        defer { try? key.delete() }
        #expect(try key.state() == .absent)
        let classic = try SecureEnclave.P256.Signing.PrivateKey()
        let made = BiometricApprovalKey.Record(
            classic: classic.dataRepresentation,
            quantum: try SecureEnclave.MLDSA87.PrivateKey().dataRepresentation,
            biometrics: Data([3])
        )
        try key.add(made)
        #expect(try key.create().classic == classic.publicKey.x963Representation)
        #expect(try key.read() == made)

        var ended = made
        ended.ended = true
        key.keep(ended)
        #expect(try key.state() == .ended)
        key.keep(.init(classic: Data([9]), quantum: Data([9]), biometrics: Data([3])))
        #expect(try key.read() == ended)

        try key.delete()
        try key.delete()
        key.keep(ended)
        #expect(try key.state() == .absent)
    }

    /// The share extension can write to the Keychain through the App Group (ADR-056).
    @Test(.enabled(if: deviceAllows(.deviceOwnerAuthentication)))
    func anItemOfTheAppGroupIsRejected() throws {
        defer { try? key.delete() }
        let item: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: "approval",
            kSecAttrSynchronizable: false,
            kSecUseDataProtectionKeychain: true,
            kSecAttrAccessGroup: "group.dev.po4yka.pact",
            kSecValueData: try PropertyListEncoder().encode(record),
        ]
        try #require(SecItemAdd(item as CFDictionary, nil) == errSecSuccess)
        #expect(throws: BiometricKeyError.unavailable) { try key.read() }
    }
}

nonisolated private func deviceAllows(_ policy: LAPolicy) -> Bool {
    unsafe LAContext().canEvaluatePolicy(policy, error: nil)
}

nonisolated private let phase = ProcessInfo.processInfo.environment["PACT_BIOMETRIC_CHECK"]
nonisolated private let message = Data("Pact ADR-054 check 1".utf8)
nonisolated private let appKey = BiometricApprovalKey(service: "dev.po4yka.pact.check.biometric")

nonisolated private struct Saved: Codable {
    let classic: Data
    let quantum: Data?
    let current: Data?
    let deprecated: Data?
    let system: String
}

nonisolated private struct DomainState {
    let current: Data?
    let deprecated: Data?
    let failure: String?
}

/// The protocol hides the deprecation from the caller. The project treats warnings as errors.
nonisolated private protocol DeprecatedDomainState {
    func read(_ context: LAContext) -> Data?
}

nonisolated private struct EvaluatedPolicy: DeprecatedDomainState {
    @available(iOS, deprecated: 18.0)
    func read(_ context: LAContext) -> Data? { context.evaluatedPolicyDomainState }
}
