// SPDX-License-Identifier: MPL-2.0

import AppIntents
#if DEBUG
    import Observation

    /// A request to open the inbox carries no contact, terms or decision.
    @MainActor @Observable final class RequestPreparation {
        static let shared = RequestPreparation()
        var pending = false
    }

    nonisolated struct PrepareRequestIntent: AppIntent {
        static let title: LocalizedStringResource = "Prepare request"
        static let description: IntentDescription? = IntentDescription(
            "Open Requests in Pact to choose a contact."
        )
        static let supportedModes: IntentModes = .foreground(.immediate)

        func perform() async throws -> some IntentResult {
            await MainActor.run { RequestPreparation.shared.pending = true }
            return .result()
        }
    }
#endif

/// Locks the vault session that the scenes share. The application delegate sets ``lock`` at
/// launch, so that ``LockVaultIntent`` locks the same session as the lock button.
enum VaultLocker {
    static var lock: () -> Void = {}
}

/// Opens Pact. The intent has no parameter, and its result has no data
/// (docs/ARCHITECTURE.md §16.3). The app opens on its usual start screen (docs/DESIGN.md §5.1).
nonisolated struct OpenPactIntent: AppIntent {
    static let title: LocalizedStringResource = "Open Pact"
    static let description: IntentDescription? = IntentDescription("Opens Pact.")
    static let supportedModes: IntentModes = .foreground(.immediate)

    func perform() async throws -> some IntentResult {
        .result()
    }
}

/// Locks the vault without opening Pact. The intent has no parameter. Its result only tells that
/// the vault is locked, and it names no vault, contact, or request data (docs/ARCHITECTURE.md
/// §16.3). A lock needs no authentication, so the intent can run from the Lock Screen.
nonisolated struct LockVaultIntent: AppIntent {
    static let title: LocalizedStringResource = "Lock vault"
    static let description: IntentDescription? = IntentDescription(
        "Locks the vault of Pact."
    )
    static let supportedModes: IntentModes = .background

    func perform() async throws -> some IntentResult & ProvidesDialog {
        await MainActor.run { VaultLocker.lock() }
        return .result(dialog: "The vault is locked.")
    }
}

/// The only system shortcuts of Pact. A shortcut never approves or declines a request, and its
/// label has no request or contact data (docs/DESIGN.md §8).
nonisolated struct PactShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: OpenPactIntent(),
            phrases: ["Open \(.applicationName)"],
            shortTitle: "Open Pact",
            systemImageName: "lock.shield"
        )
        #if DEBUG
            AppShortcut(
                intent: PrepareRequestIntent(),
                phrases: ["Prepare a request in \(.applicationName)"],
                shortTitle: "Prepare request",
                systemImageName: "square.and.pencil"
            )
        #endif
        AppShortcut(
            intent: LockVaultIntent(),
            phrases: [
                "Lock the vault in \(.applicationName)",
                "Lock \(.applicationName)",
            ],
            shortTitle: "Lock vault",
            systemImageName: "lock"
        )
    }
}
