// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation
import LocalAuthentication
import Security
import Testing

/// Check 1 of ADR-054: does a Secure Enclave key with `biometryCurrentSet` still sign after a
/// change of the biometric set. The steps are in docs/DEVICE-TEST-PLAN.md. A refusal of the system
/// is a result: the test prints it and passes.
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
        default: Issue.record("Set PACT_BIOMETRIC_CHECK to make, sign or delete")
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
        attempt("p256 sign") { context in
            let key = try SecureEnclave.P256.Signing.PrivateKey(
                dataRepresentation: saved.classic,
                authenticationContext: context
            )
            let signature = try key.signature(for: message)
            return key.publicKey.isValidSignature(signature, for: message)
        }
        if let handle = saved.quantum {
            attempt("mldsa87 sign") { context in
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
    private func attempt(_ step: String, _ body: (LAContext) throws -> Bool) {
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

nonisolated private let phase = ProcessInfo.processInfo.environment["PACT_BIOMETRIC_CHECK"]
nonisolated private let message = Data("Pact ADR-054 check 1".utf8)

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
