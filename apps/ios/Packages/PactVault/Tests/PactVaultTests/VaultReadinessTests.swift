// SPDX-License-Identifier: MPL-2.0

import CryptoKit
import LocalAuthentication
import Testing

@testable import PactVault

@Suite struct VaultReadinessTests {
    @Test func enclaveAvailabilityComesFromTheDevice() async {
        let result = await VaultReadiness.check()
        #expect(result.secureEnclaveAvailable == SecureEnclave.isAvailable)
    }

    @Test func aMissingPasscodeRequiresSetupEvenWithBiometrics() {
        let result = VaultAuthentication(available: false, error: .passcodeNotSet, biometrics: true)
        #expect(result == .needsPasscode)
    }

    @Test func aTemporaryFailureDoesNotImplyAMissingPasscode() {
        let result = VaultAuthentication(available: false, error: .systemCancel, biometrics: false)
        #expect(result == .authenticationUnavailable)
    }

    @Test(arguments: [
        (LABiometryType.faceID, "In Settings, open Face ID & Passcode and turn on a passcode."),
        (.touchID, "In Settings, open Touch ID & Passcode and turn on a passcode."),
        (.none, "In Settings, turn on a device passcode."),
    ])
    func aMissingPasscodeNamesTheSettingsItem(biometry: LABiometryType, text: String) {
        let readiness = VaultReadiness(
            authentication: .needsPasscode,
            secureEnclaveAvailable: true,
            biometry: biometry
        )
        #expect(readiness.authenticationGuidance.key == text)
    }

    @Test func otherStatesKeepTheirGuidance() {
        let readiness = VaultReadiness(
            authentication: .passcode,
            secureEnclaveAvailable: true,
            biometry: .faceID
        )
        #expect(readiness.authenticationGuidance.key == "Use your device passcode.")
    }

    @Test(arguments: [false, true])
    func deviceAuthenticationDoesNotRequireBiometrics(available: Bool) {
        let result = VaultAuthentication(available: true, error: nil, biometrics: available)
        #expect(result == (available ? .biometrics : .passcode))
    }
}
