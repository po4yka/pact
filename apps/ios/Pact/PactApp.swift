// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import PactVault
import SwiftUI
import UIKit
#if DEBUG
    import PactRequests
    import UserNotifications
#endif

/// The application shares one vault controller across its scenes.
@main
struct PactApp: App {
    @UIApplicationDelegateAdaptor(PactAppDelegate.self) private var delegate

    var body: some Scene {
        WindowGroup {
            root
                .environment(\.locale, Locale.autoupdatingCurrent.latinDigits)
                .environment(\.pactCore, delegate.composition.core)
                .privacyCover { capture in
                    delegate.composition.vault.setScreenVisible(capture == .notCaptured)
                    #if DEBUG
                        delegate.composition.trial?.setCaptured(capture != .notCaptured)
                    #endif
                }
        }
    }
}

/// UIKit delivers these transitions on the main thread. Invalidate before returning from the
/// notification, including while a worker waits for the Keychain prompt.
extension PactApp {
    #if DEBUG
        private var testAppearance: ColorScheme? {
            let arguments = ProcessInfo.processInfo.arguments
            guard arguments.contains(UITestFakeCore.launchArgument) else { return nil }
            return arguments.contains("-PactUITestDark") ? .dark : .light
        }
    #endif

    @ViewBuilder private var root: some View {
        #if DEBUG
            RootView(
                vault: delegate.composition.vault,
                approvals: delegate.composition.approvals,
                trial: delegate.composition.trial
            )
            .preferredColorScheme(testAppearance)
        #else
            RootView(vault: delegate.composition.vault, approvals: delegate.composition.approvals)
        #endif
    }
}

final class PactAppDelegate: NSObject, UIApplicationDelegate {
    let composition: AppComposition

    override convenience init() {
        self.init(composition: .forLaunch())
    }

    /// Tests give a composition with a fake core.
    init(composition: AppComposition) {
        self.composition = composition
        super.init()
    }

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
        #if DEBUG
            if let trial = composition.trial {
                UNUserNotificationCenter.current().delegate = self
                Task { try? await UNUserNotificationCenter.current().setBadgeCount(0) }
                TrialCloudAlerts.install()
                TrialCallerAdvice.install()
                watch(trial)
            }
        #endif
        return true
    }

    /// Rejects each third-party keyboard (docs/ARCHITECTURE.md §13.8): such a
    /// keyboard gets each key that the user types into a field of Pact.
    func application(
        _ application: UIApplication,
        shouldAllowExtensionPointIdentifier extensionPointIdentifier:
            UIApplication.ExtensionPointIdentifier
    ) -> Bool {
        extensionPointIdentifier != .keyboard
    }

    #if DEBUG
        /// The end conditions of the trial session (ADR-038). Background entry
        /// and return are per process, not per scene.
        private func watch(_ trial: TrialSessionHolder) {
            let vault = composition.vault
            VaultLocker.lock = {
                vault.lock()
                trial.end()
            }
            vault.onManualLock = { trial.end() }
            let center = NotificationCenter.default
            center.addObserver(
                self,
                selector: #selector(processDidEnterBackground),
                name: UIApplication.didEnterBackgroundNotification,
                object: nil
            )
            center.addObserver(
                self,
                selector: #selector(processWillEnterForeground),
                name: UIApplication.willEnterForegroundNotification,
                object: nil
            )
            center.addObserver(
                self,
                selector: #selector(screenshotTaken),
                name: UIApplication.userDidTakeScreenshotNotification,
                object: nil
            )
            trial.prepare()
        }

        @objc private func processDidEnterBackground(_ notification: Notification) {
            composition.trial?.enterBackground()
        }

        @objc private func processWillEnterForeground(_ notification: Notification) {
            composition.trial?.enterForeground()
        }

        @objc private func screenshotTaken(_ notification: Notification) {
            composition.trial?.end(.screenshot)
        }
    #endif

    @objc private func sceneDidEnterBackground(_ notification: Notification) {
        composition.vault.lock()
    }

    /// The screen locks. It also arrives while Pact is in the background, and
    /// it ends the trial session there too.
    func applicationProtectedDataWillBecomeUnavailable(_ application: UIApplication) {
        composition.vault.lock()
        #if DEBUG
            composition.trial?.end()
        #endif
    }
}

#if DEBUG
    extension PactAppDelegate: UNUserNotificationCenterDelegate {
        nonisolated func userNotificationCenter(
            _ center: UNUserNotificationCenter,
            willPresent notification: UNNotification,
            withCompletionHandler completionHandler:
                @escaping (UNNotificationPresentationOptions) -> Void
        ) {
            completionHandler([.banner, .list])
        }
    }
#endif
