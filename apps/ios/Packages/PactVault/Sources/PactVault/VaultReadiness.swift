// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation
import LocalAuthentication

/// A prompt-free check. The Keychain still enforces the policy for each item.
nonisolated struct VaultReadiness: Sendable {
    let authentication: VaultAuthentication
    let secureEnclaveAvailable: Bool

    @concurrent
    static func check() async -> Self {
        let context = LAContext()
        var error: NSError?
        let available = unsafe context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error)
        let authentication = VaultAuthentication(
            available: available,
            error: (error as? LAError)?.code,
            biometrics: available
                && (unsafe context.canEvaluatePolicy(
                    .deviceOwnerAuthenticationWithBiometrics,
                    error: nil
                ))
        )
        return Self(
            authentication: authentication,
            secureEnclaveAvailable: SecureEnclave.isAvailable
        )
    }

    var signingGuidance: LocalizedStringResource {
        if secureEnclaveAvailable {
            vaultText("Secure Enclave is available. Signing needs a separate key check.")
        } else {
            vaultText("Secure Enclave signing is unavailable. The local vault uses the Keychain.")
        }
    }
}

nonisolated enum VaultAuthentication: Equatable, Sendable {
    case needsPasscode
    case authenticationUnavailable
    case passcode
    case biometrics

    init(available: Bool, error: LAError.Code?, biometrics: Bool) {
        if !available {
            self = error == .passcodeNotSet ? .needsPasscode : .authenticationUnavailable
        } else {
            self = biometrics ? .biometrics : .passcode
        }
    }

    var guidance: LocalizedStringResource {
        switch self {
        case .needsPasscode:
            vaultText("Set a device passcode in Settings. Then return to Pact.")
        case .authenticationUnavailable:
            vaultText("Device authentication is unavailable. Unlock your device and try again.")
        case .passcode:
            vaultText("Use your device passcode.")
        case .biometrics:
            vaultText("Use biometric authentication or your device passcode.")
        }
    }
}
