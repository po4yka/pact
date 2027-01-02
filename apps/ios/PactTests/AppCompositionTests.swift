// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactVault
import Testing

@testable import Pact

/// These tests run inside the application on a simulator. They prove the
/// path from the composition root to the Rust core.
@Suite struct AppCompositionTests {
    @MainActor
    @Test func onlyLeavingTheVaultTabLocksTheSession() {
        var cancellations = 0
        let vault = VaultModel(cancelProbes: { cancellations += 1 }) {
            () throws(PactCoreError) -> any PactVault in throw .locked
        }
        var tab = RootTab.about
        tab.select(.vault, vault: vault)
        tab.select(.vault, vault: vault)
        #expect(cancellations == 0)
        tab.select(.about, vault: vault)
        #expect(cancellations == 1)
        #expect(tab == .about)
    }

    @Test func practiceCodesOnlyDifferInTheChosenRow() {
        for difference: Int? in [nil, 1, 2, 3, 4] {
            let exercise = CodeExercise(difference: difference)
            #expect(exercise.rows.count == 4)
            for (index, row) in exercise.rows.enumerated() {
                #expect(row.first.count == 4 && row.second.count == 4)
                #expect((row.first != row.second) == (index + 1 == difference))
            }
        }
    }

    @Test func theLiveCompositionReachesTheRustCore() async throws {
        let info = try await AppComposition.live.core.coreInfo()

        #expect(!info.coreVersion.isEmpty)
        #expect(
            info.profiles.map(\.id.rawValue) == ["Pact-Sign-1", "Pact-Seal-2", "Pact-Vault-1"]
        )
    }

    @Test func aLaunchWithoutTheTestArgumentUsesTheRustCore() {
        let composition = AppComposition.forLaunch(arguments: ["Pact"])

        #expect(composition.core is RustPactCore)
    }

    #if DEBUG
        @MainActor
        @Test func callerAdviceNeedsBothTheSystemAndTheTrialEntitlement() {
            #expect(TrialCallerAdvice.check(for: nil) == nil)
            #expect(TrialCallerAdvice.check(for: "Pact/Pact.entitlements") == nil)
            #expect(TrialCallerAdvice.check(for: "Other-Trial-Insights.entitlements") == nil)
            let check = TrialCallerAdvice.check(for: "Trial-Insights.entitlements")
            if #available(iOS 27.0, *) {
                #expect(check != nil)
            } else {
                #expect(check == nil)
            }
        }

        @Test func theTestArgumentSelectsTheFakeCoreOfTheUITests() async throws {
            let composition = AppComposition.forLaunch(
                arguments: ["Pact", UITestFakeCore.launchArgument]
            )

            #expect(composition.core is UITestFakeCore)
            #expect(try await composition.core.coreInfo().coreVersion == UITestFakeCore.version)
        }
    #endif
}
