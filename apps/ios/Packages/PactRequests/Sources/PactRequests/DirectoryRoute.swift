// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import SwiftUI

    /// A screen that a row of the directory opens. The directory owns it, because a completed step
    /// can remove the row while its screen is open.
    enum DirectoryRoute: Hashable {
        case trust
        case keyChange(Data)
        case blocked

        /// The screen with the reason of a pause, or nil for a contact that accepts requests.
        /// A key change cannot continue before the trust history permits it.
        static func pause(
            of contact: SavedContact,
            trust: ContactTrust,
            snapshot: JournalSnapshot
        ) -> DirectoryRoute? {
            if trust.paused(contact) { return .trust }
            return snapshot.rotating(contact) ? .keyChange(contact.id) : nil
        }
    }

    struct DirectoryRoutes: ViewModifier {
        let model: SavedInbox
        @Binding var route: DirectoryRoute?

        func body(content: Content) -> some View {
            content
                .navigationDestination(item: $route) {
                    DirectoryRouteScreen(model: model, route: $0)
                }
                .onChange(of: model.snapshot == nil) { _, locked in
                    if locked { route = nil }
                }
        }
    }

    /// The content reads the model in the body of its own view. A destination closure does not
    /// follow the changes of the model, and the screen then stays disabled after an operation.
    private struct DirectoryRouteScreen: View {
        let model: SavedInbox
        let route: DirectoryRoute

        var body: some View {
            Group {
                if let snapshot = model.snapshot { screen(snapshot) }
            }
            .toolbar { LockJournal(model: model) }
            .disabled(!model.canSwitch)
        }

        @ViewBuilder private func screen(_ snapshot: JournalSnapshot) -> some View {
            switch route {
            case .trust:
                TrustPanel(model: model).systemAccent()
            case .keyChange(let id):
                if let contact = snapshot.contacts.first(where: { $0.id == id }) {
                    RotationPanel(model: model, contact: contact).systemAccent()
                }
            case .blocked:
                BlockedDevices(model: model, snapshot: snapshot)
            }
        }
    }

    /// The row that opens the reason of a pause.
    struct PauseReason: View {
        let contact: SavedContact
        let reason: DirectoryRoute
        let open: () -> Void

        var body: some View {
            let trust = reason == .trust
            DirectoryRow(
                title: trust
                    ? requestsText("Trust history and permissions")
                    : requestsText("Resume key change"),
                symbol: trust ? "person.badge.shield.checkmark" : "key",
                action: open
            )
            .accessibilityValue(Text(verbatim: contact.localAlias ?? contact.name))
            .accessibilityIdentifier("directory.pauseReason")
        }
    }

    struct DirectoryRow: View {
        let title: LocalizedStringResource
        let symbol: String
        var count: Int?
        let action: () -> Void

        var body: some View {
            Button(action: action) {
                HStack {
                    Label {
                        Text(title)
                    } icon: {
                        Image(systemName: symbol)
                    }
                    Spacer()
                    if let count { Text(count, format: .number) }
                    Image(systemName: "chevron.forward")
                        .font(.footnote.weight(.semibold))
                        .accessibilityHidden(true)
                }
            }
        }
    }
#endif
