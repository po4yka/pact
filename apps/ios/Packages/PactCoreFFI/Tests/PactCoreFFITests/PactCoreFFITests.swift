// SPDX-License-Identifier: MPL-2.0

import PactCoreBindings
import SwiftUI
import Testing

@testable import PactCoreFFI

/// These tests call the real Rust core through the XCFramework. They run on
/// an iOS simulator or a device.
@Suite struct RustPactCoreTests {
    @Test func theRustCoreReportsItsVersion() async throws {
        let info = try await RustPactCore().coreInfo()

        let components = info.coreVersion.split(separator: ".")
        #expect(components.count == 3)
        #expect(components.allSatisfy { Int($0) != nil })
    }

    @Test func theRustCoreReportsTheThreeCandidateProfiles() async throws {
        let info = try await RustPactCore().coreInfo()

        #expect(
            info.profiles == [
                CryptoProfile(
                    id: ProfileID(rawValue: "Pact-Sign-1"),
                    purpose: .signature,
                    status: .candidate
                ),
                CryptoProfile(
                    id: ProfileID(rawValue: "Pact-Seal-2"),
                    purpose: .capsuleEncryption,
                    status: .candidate
                ),
                CryptoProfile(
                    id: ProfileID(rawValue: "Pact-Vault-1"),
                    purpose: .localStorageEncryption,
                    status: .implementedCandidate
                ),
            ]
        )
    }
}

@Suite struct ErrorMappingTests {
    private struct ForeignError: Error {}

    @Test func eachErrorOfTheBindingsMapsToItsCategory() {
        let expected: [(PactCoreBindings.PactError, PactCoreError)] = [
            (.UnsupportedCapability, .unsupportedCapability),
            (.Locked, .locked),
            (.Cancelled, .cancelled),
            (.InvalidEvidence, .invalidEvidence),
            (.StaleState, .staleState),
            (.StorageFailure, .storageFailure),
            (.MalformedInput, .malformedInput),
            (.InternalFailure, .internalFailure),
            (.OutcomeUnknown, .outcomeUnknown),
        ]

        #expect(expected.map(\.1) == PactCoreError.allCases)
        for (bindingError, category) in expected {
            #expect(PactCoreError(bindingError) == category)
            #expect(throws: category) {
                try callCore { throw bindingError }
            }
        }
    }

    @Test func aResultPassesThroughWithoutAChange() throws {
        #expect(try callCore { 7 } == 7)
    }

    @Test func anErrorOutsideTheTypedErrorIsAnInternalFailure() {
        #expect(throws: PactCoreError.internalFailure) {
            try callCore { throw ForeignError() }
        }
    }

    @Test func theFailClosedCoreRejectsTheCall() async {
        await #expect(throws: PactCoreError.unsupportedCapability) {
            try await UnavailablePactCore().coreInfo()
        }
    }

    @Test func theDefaultCoreOfTheEnvironmentFailsClosed() async {
        let core = EnvironmentValues().pactCore
        await #expect(throws: PactCoreError.unsupportedCapability) {
            try await core.coreInfo()
        }
    }
}
