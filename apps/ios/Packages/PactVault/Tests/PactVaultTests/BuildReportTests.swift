// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import Testing

@testable import PactVault

struct BuildReportTests {
    @Test func onlyKnownProfileNamesAndNumericVersionsCanEnterTheReport() {
        let known = CryptoProfile(
            id: ProfileID(rawValue: "Pact-Sign-1"),
            purpose: .signature,
            status: .candidate
        )
        let unknown = CryptoProfile(
            id: ProfileID(rawValue: "Private contact"),
            purpose: .signature,
            status: .candidate
        )
        let info = CoreInfo(coreVersion: "1.2\nPrivate", profiles: [unknown, known])
        let text = BuildReport(trial: false, info: info, version: "1.2.0", build: "42").text
        #expect(!text.contains("Private"))
        #expect(text.contains("Pact iOS 1.2.0 (42)"))
        #expect(text.contains("Pact-Sign-1: candidate"))
        #expect(text.contains("Public exchange: off"))
        #expect(!text.contains("trial"))
    }
}
