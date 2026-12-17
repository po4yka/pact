// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactPlatform
import PactVault
import UIKit

/// The composition root (docs/PLATFORM-STACK.md §4.6).
///
/// It creates each service one time. The application gives the services to
/// the view hierarchy through the environment. Pact uses no DI library. Tests
/// and previews create their own composition with fakes.
struct AppComposition {
    /// The Rust core.
    let core: any PactCore

    /// The service that commits the decision of the user. The real core
    /// fails closed until it has a release call.
    let approvals: any ApprovalService

    /// The shared view model. Keychain prompts start only after an explicit vault action.
    let vault: VaultModel

    init(core: any PactCore, approvals: any ApprovalService) {
        self.core = core
        self.approvals = approvals
        vault = VaultModel(cancelProbes: core.cancelStorageProbes) {
            () throws(PactCoreError) -> any PactVault in
            guard UIApplication.shared.applicationState == .active,
                UIApplication.shared.isProtectedDataAvailable
            else { throw .locked }
            let directory = try VaultDirectory.prepare()
            let storage = KeychainSecureStorage(
                promptReason: String(localized: "Unlock protected Pact data on this device.")
            )
            return try RustPactVault(
                directory: directory.location.path,
                storage: storage,
                readBootTime: DeviceBootClock.read,
                protectFiles: directory.protectFiles
            )
        }
    }

    #if DEBUG
        private init(testCore: UITestFakeCore, entry: UITestVault.State) {
            core = testCore
            approvals = testCore
            vault = VaultModel(cancelProbes: testCore.cancelStorageProbes) { UITestVault(entry) }
        }
    #endif

    /// The composition of the real application.
    static let live: AppComposition = {
        let core = RustPactCore()
        return AppComposition(core: core, approvals: core)
    }()

    /// The composition for a launch with the process arguments `arguments`.
    ///
    /// A debug build uses the fake core of the UI tests when the arguments
    /// contain ``UITestFakeCore/launchArgument``. A release build does not
    /// compile the fake core, so it always uses the live composition
    /// (INVARIANTS.md, invariant 10).
    static func forLaunch(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> AppComposition {
        #if DEBUG
            if arguments.contains(UITestFakeCore.launchArgument) {
                let core = UITestFakeCore()
                if let key = arguments.firstIndex(of: "-PactUITestVault") {
                    let value = arguments.dropFirst(key + 1).first
                    let entry = value.flatMap(UITestVault.State.init(rawValue:)) ?? .failure
                    return AppComposition(testCore: core, entry: entry)
                }
                return AppComposition(core: core, approvals: core)
            }
        #endif
        return live
    }
}
