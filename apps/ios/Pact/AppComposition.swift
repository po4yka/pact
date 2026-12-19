// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactPlatform
import PactRequests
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

    #if DEBUG
        /// The trial session of a debug build with the trial path
        /// (ADR-038). `nil` shows the practice in the requests area.
        let trial: TrialSessionHolder?
    #endif

    init(core: any PactCore, approvals: any ApprovalService) {
        #if DEBUG
            self.init(core: core, approvals: approvals, trial: nil)
        #else
            self.core = core
            self.approvals = approvals
            vault = Self.makeVault(core: core)
        #endif
    }

    #if DEBUG
        init(core: any PactCore, approvals: any ApprovalService, trial: TrialSessionHolder?) {
            self.core = core
            self.approvals = approvals
            self.trial = trial
            vault = Self.makeVault(core: core)
        }
    #endif

    private static func makeVault(core: any PactCore) -> VaultModel {
        VaultModel(cancelProbes: core.cancelStorageProbes) {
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
        private init(
            testCore: UITestFakeCore,
            entry: UITestVault.State,
            trial: TrialSessionHolder?
        ) {
            core = testCore
            approvals = testCore
            self.trial = trial
            vault = VaultModel(cancelProbes: testCore.cancelStorageProbes) { UITestVault(entry) }
        }
    #endif

    /// The composition of the real application.
    static let live: AppComposition = {
        let core = RustPactCore()
        #if DEBUG
            return AppComposition(core: core, approvals: core, trial: deviceTrial())
        #else
            return AppComposition(core: core, approvals: core)
        #endif
    }()

    #if DEBUG
        /// The trial session of this device: the signer of the device and the
        /// engine of the core. `nil` when the build has no trial path.
        static func deviceTrial() -> TrialSessionHolder? {
            guard TrialEngines.isCompiled else { return nil }
            return TrialSessionHolder(open: {
                let requests = TrialRequestSession(
                    signer: DeviceTrialSigner(),
                    deviceName: TrialDeviceName.normalized(UIDevice.current.name)
                        ?? TrialDeviceName.fallback,
                    journal: DeviceJournal()
                )
                return TrialSession(
                    model: InboxModel(session: requests, pairing: requests),
                    requests: requests,
                    saved: SavedInbox(session: requests)
                )
            })
        }
    #endif

    #if DEBUG
        /// The launch argument of a UI test that needs the practice in the
        /// requests area of a debug build: the live core without the trial
        /// session.
        static let practiceArgument = "-PactUITestPractice"
    #endif

    /// The composition for a launch with the process arguments `arguments`.
    ///
    /// A debug build uses the fake core of the UI tests when the arguments
    /// contain ``UITestFakeCore/launchArgument``, and the live core without
    /// the trial session when they contain ``practiceArgument``. A release
    /// build does not
    /// compile the fake core, so it always uses the live composition
    /// (INVARIANTS.md, invariant 10).
    static func forLaunch(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> AppComposition {
        #if DEBUG
            if arguments.contains(UITestFakeCore.launchArgument) {
                let core = UITestFakeCore()
                let trial = UITestTrial.scenario(arguments: arguments)?.holder()
                if let key = arguments.firstIndex(of: "-PactUITestVault") {
                    let value = arguments.dropFirst(key + 1).first
                    let entry = value.flatMap(UITestVault.State.init(rawValue:)) ?? .failure
                    return AppComposition(testCore: core, entry: entry, trial: trial)
                }
                return AppComposition(core: core, approvals: core, trial: trial)
            }
            if arguments.contains(Self.practiceArgument) {
                let core = RustPactCore()
                return AppComposition(core: core, approvals: core, trial: nil)
            }
        #endif
        return live
    }
}
