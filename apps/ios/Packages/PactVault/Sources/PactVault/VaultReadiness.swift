// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import Foundation
import LocalAuthentication

/// A prompt-free check. The Keychain still enforces the policy for each item.
nonisolated struct VaultReadiness: Sendable {
    let authentication: VaultAuthentication
    let secureEnclaveAvailable: Bool
    /// Names the Settings item for the passcode. iOS has no link to that item.
    var biometry: LABiometryType = .none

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
            secureEnclaveAvailable: SecureEnclave.isAvailable,
            biometry: context.biometryType
        )
    }

    var signingGuidance: LocalizedStringResource {
        if secureEnclaveAvailable {
            vaultText(
                "This device has protected hardware for keys. Signing keys need a separate check."
            )
        } else {
            vaultText(
                """
                This device has no protected hardware for keys. \
                The vault keeps its keys in the system keychain.
                """
            )
        }
    }

    var authenticationGuidance: LocalizedStringResource {
        guard authentication == .needsPasscode else { return authentication.guidance }
        return switch biometry {
        case .faceID: vaultText("In Settings, open Face ID & Passcode and turn on a passcode.")
        case .touchID: vaultText("In Settings, open Touch ID & Passcode and turn on a passcode.")
        default: vaultText("In Settings, turn on a device passcode.")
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
            vaultText("In Settings, turn on a device passcode.")
        case .authenticationUnavailable:
            vaultText(
                "Device authentication is temporarily unavailable. Check again later."
            )
        case .passcode:
            vaultText("Use your device passcode.")
        case .biometrics:
            vaultText("Use biometric authentication or your device passcode.")
        }
    }
}
