// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation
import LocalAuthentication
import SwiftUI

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

    var signingGuidance: LocalizedStringKey {
        if secureEnclaveAvailable {
            "Secure Enclave is available. P-256 and ML-DSA-87 signing need separate key checks."
        } else {
            "Secure Enclave signing is unavailable. The local vault uses the Keychain."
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

    var guidance: LocalizedStringKey {
        switch self {
        case .needsPasscode:
            "Set a device passcode in Settings. Then return to Pact."
        case .authenticationUnavailable:
            "Device authentication is unavailable. Unlock this iPhone and try again."
        case .passcode:
            "Use your device passcode. Biometric authentication is unavailable."
        case .biometrics:
            "Use biometric authentication or your device passcode."
        }
    }
}
