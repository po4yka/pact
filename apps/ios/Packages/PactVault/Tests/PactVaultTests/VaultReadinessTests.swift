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

    @Test(arguments: [false, true])
    func deviceAuthenticationDoesNotRequireBiometrics(available: Bool) {
        let result = VaultAuthentication(available: true, error: nil, biometrics: available)
        #expect(result == (available ? .biometrics : .passcode))
    }
}
