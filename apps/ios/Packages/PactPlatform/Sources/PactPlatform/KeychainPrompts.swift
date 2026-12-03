// SPDX-License-Identifier: MPL-2.0

internal import Foundation
internal import LocalAuthentication
internal import PactCoreFFI
internal import Synchronization

/// One authorization context. NotificationCenter can cancel it from another thread.
final class KeychainPrompt: NSObject {
    private let context: LAContext

    init(context: LAContext) {
        self.context = context
    }

    @objc func invalidate(_ notification: Notification) {
        context.invalidate()
    }
}

/// One cancellation domain for a vault handle. The lock never covers a Keychain call.
final class KeychainPrompts: Sendable {
    private static let cancellation = Notification.Name("PactVaultAuthorizationCancelled")
    private let observers = NotificationCenter()
    private let retired = Mutex(false)

    func requireActive() throws(PactCoreError) {
        if retired.withLock({ $0 }) { throw .locked }
    }

    func register(_ prompt: KeychainPrompt) throws(PactCoreError) {
        observers.addObserver(
            prompt,
            selector: #selector(KeychainPrompt.invalidate),
            name: Self.cancellation,
            object: nil
        )
        // Register first so a retirement after this check must reach the context.
        if retired.withLock({ $0 }) {
            remove(prompt)
            throw .locked
        }
    }

    func remove(_ prompt: KeychainPrompt) {
        observers.removeObserver(prompt, name: Self.cancellation, object: nil)
    }

    func cancel() {
        retired.withLock { $0 = true }
        observers.post(name: Self.cancellation, object: nil)
    }
}
