// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import PactVault
import SwiftUI
import UIKit

/// The application shares one vault controller across its scenes.
@main
struct PactApp: App {
    @UIApplicationDelegateAdaptor(PactAppDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            RootView(vault: delegate.composition.vault, approvals: delegate.composition.approvals)
                .environment(\.pactCore, delegate.composition.core)
                .privacyCover { capture in
                    delegate.composition.vault.setScreenVisible(capture == .notCaptured)
                }
        }
    }
}

/// UIKit delivers these transitions on the main thread. Invalidate before returning from the
/// notification, including while a worker waits for the Keychain prompt.
final class PactAppDelegate: NSObject, UIApplicationDelegate {
    let composition = AppComposition.forLaunch()

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        let vault = composition.vault
        VaultLocker.lock = { vault.lock() }
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(sceneDidEnterBackground),
            name: UIScene.didEnterBackgroundNotification,
            object: nil
        )
        return true
    }

    @objc private func sceneDidEnterBackground(_ notification: Notification) {
        composition.vault.lock()
    }

    func applicationProtectedDataWillBecomeUnavailable(_ application: UIApplication) {
        composition.vault.lock()
    }
}
