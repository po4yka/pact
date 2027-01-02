// SPDX-License-Identifier: MPL-2.0

import CryptoTokenKit
import Foundation
import LocalAuthentication
import Testing

@testable import PactPlatform

/// The decisions of the biometric key. The tests of its Keychain item are in
/// `PactTests/BiometricKeyCheck.swift`.
@Suite("Biometric key decisions")
struct BiometricApprovalKeyMappingTests {
    private let made = Data([1])
    private let other = Data([2])

    private var record: BiometricApprovalKey.Record {
        BiometricApprovalKey.Record(classic: Data(), quantum: Data(), biometrics: made)
    }

    private func state(
        _ hash: Data?,
        _ failure: LAError.Code? = nil
    ) throws -> BiometricKeyState {
        try BiometricApprovalKey.state(of: record, hash: hash, failure: failure)
    }

    @Test func theSameBiometricSetIsReady() throws {
        #expect(try state(made) == .ready)
    }

    @Test func aChangedSetAloneDoesNotEndTheKey() throws {
        #expect(try state(other) == .unconfirmed)
        #expect(try state(nil) == .unconfirmed)
    }

    @Test func aPhoneWithoutBiometricsEndsTheKey() throws {
        #expect(try state(nil, .biometryNotEnrolled) == .ended)
    }

    @Test func aLockoutDoesNotEndTheKey() throws {
        #expect(try state(made, .biometryLockout) == .ready)
        #expect(try state(nil, .biometryLockout) == .unconfirmed)
        #expect(try state(other, .biometryLockout) == .unconfirmed)
    }

    @Test func aKeyThatEndedStaysEnded() throws {
        var ended = record
        ended.ended = true
        #expect(try BiometricApprovalKey.state(of: ended, hash: made, failure: nil) == .ended)
    }

    @Test func aPhoneThatCannotTellGivesNoState() {
        #expect(throws: BiometricKeyError.unavailable) {
            try state(made, .biometryNotAvailable)
        }
    }

    @Test func onlyAnEndedKeyErrorWithAChangedSetEndsTheKey() {
        checkKeyError(.corruptedData)
        if #available(iOS 27.0, *) {
            checkKeyError(.invalidatedDeviceKey)
        } else {
            let unknownOnIOS26 = NSError(domain: TKErrorDomain, code: -10)
            #expect(
                BiometricApprovalKey.failure(of: unknownOnIOS26, setChanged: true) == .unavailable
            )
        }
        let another = NSError(domain: TKErrorDomain, code: TKError.Code.communicationError.rawValue)
        #expect(BiometricApprovalKey.failure(of: another, setChanged: true) == .unavailable)
    }

    private func checkKeyError(_ code: TKError.Code) {
        let general = NSError(domain: TKErrorDomain, code: code.rawValue)
        let otherDomain = NSError(domain: NSCocoaErrorDomain, code: code.rawValue)
        #expect(BiometricApprovalKey.failure(of: general, setChanged: true) == .ended)
        #expect(BiometricApprovalKey.failure(of: general, setChanged: false) == .unavailable)
        #expect(BiometricApprovalKey.failure(of: otherDomain, setChanged: true) == .unavailable)
    }

    @Test(arguments: [
        (LAError.Code.userCancel, BiometricKeyError.cancelled),
        (.appCancel, .cancelled),
        (.systemCancel, .cancelled),
        (.userFallback, .cancelled),
        (.invalidContext, .cancelled),
        (.biometryLockout, .lockedOut),
        (.biometryNotEnrolled, .ended),
        (.authenticationFailed, .notRecognized),
        (.biometryNotAvailable, .unavailable),
        (.passcodeNotSet, .unavailable),
    ])
    func eachResultOfThePromptHasItsError(code: LAError.Code, error: BiometricKeyError) {
        #expect(BiometricApprovalKey.error(of: code) == error)
        #expect(BiometricApprovalKey.failure(of: LAError(code), setChanged: true) == error)
    }

    @Test func theAccessRuleHasNoPasscodePath() throws {
        let rule = try BiometricApprovalKey.accessControl()
        let flags: SecAccessControlCreateFlags = [.privateKeyUsage, .biometryCurrentSet]
        let biometric = SecAccessControlCreateWithFlags(
            nil,
            kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
            flags,
            nil
        )
        let presence = SecAccessControlCreateWithFlags(
            nil,
            kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
            [.privateKeyUsage, .userPresence],
            nil
        )
        #expect(CFCopyDescription(rule) as String? == CFCopyDescription(biometric) as String?)
        #expect(CFCopyDescription(rule) as String? != CFCopyDescription(presence) as String?)
    }
}
