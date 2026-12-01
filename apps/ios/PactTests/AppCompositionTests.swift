// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import Testing

@testable import Pact

/// These tests run inside the application on a simulator. They prove the
/// path from the composition root to the Rust core.
@Suite struct AppCompositionTests {
    @Test func theLiveCompositionReachesTheRustCore() async throws {
        let info = try await AppComposition.live.core.coreInfo()

        #expect(!info.coreVersion.isEmpty)
        #expect(
            info.profiles.map(\.id.rawValue) == ["Pact-Sign-1", "Pact-Seal-1", "Pact-Vault-1"]
        )
    }

    @Test func aLaunchWithoutTheTestArgumentUsesTheRustCore() {
        let composition = AppComposition.forLaunch(arguments: ["Pact"])

        #expect(composition.core is RustPactCore)
    }

    // The fake core exists only in a debug build.
    #if DEBUG
        @Test func theTestArgumentSelectsTheFakeCoreOfTheUITests() async throws {
            let composition = AppComposition.forLaunch(
                arguments: ["Pact", UITestFakeCore.launchArgument]
            )

            #expect(composition.core is UITestFakeCore)
            #expect(try await composition.core.coreInfo().coreVersion == UITestFakeCore.version)
        }
    #endif
}
