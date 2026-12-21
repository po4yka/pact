// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactDesign
import SwiftUI

/// The mark of the contact that the last pairing added. The highlight is a neutral gray and shows
/// for a short time. The text stays until the next operation, so the color is not the only sign.
enum NewContact {
    /// The time before the announcement, so that VoiceOver first reads the screen that the closed
    /// pairing shows.
    static let announcementDelay = Duration.seconds(1)
    /// The rest of the time of the highlight.
    static let highlightRest = Duration.seconds(1)

    static let highlight = Color(uiColor: .systemGray5)
    static let row = Color(uiColor: .secondarySystemGroupedBackground)

    static var text: LocalizedStringResource { requestsText("New contact") }
}

/// The text below the name of a new contact.
struct NewContactLabel: View {
    var body: some View {
        Text(NewContact.text)
            .font(.subheadline.weight(.semibold))
            .accessibilityIdentifier("directory.newContact")
    }
}

extension View {
    /// The background of the row of a contact. A row that is not new keeps the background of the
    /// list, with its own pressed state.
    func newContactRow(_ contact: Data, new: Data?, highlighted: Data?) -> some View {
        listRowBackground(
            new == contact
                ? (highlighted == contact ? NewContact.highlight : NewContact.row) : nil
        )
    }

    /// Scrolls the list to the new contact, highlights it for a short time, and announces it one
    /// time. With Reduce Motion the highlight ends without a fade. Only the list of the Requests
    /// tab is active, because each pairing ends there.
    func highlightsNewContact(
        _ model: SavedInbox,
        _ highlighted: Binding<Data?>,
        isActive: Bool
    ) -> some View {
        modifier(NewContactArrival(model: model, highlighted: highlighted, isActive: isActive))
    }
}

private struct NewContactArrival: ViewModifier {
    let model: SavedInbox
    @Binding var highlighted: Data?
    let isActive: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        ScrollViewReader { proxy in
            content.task(id: model.newContact) {
                highlighted = nil
                guard isActive, let contact = model.takeArrival() else { return }
                highlighted = contact
                proxy.scrollTo(contact, anchor: .center)
                try? await Task.sleep(for: NewContact.announcementDelay)
                guard !Task.isCancelled else { return }
                AccessibilityNotification.Announcement(String(localized: NewContact.text)).post()
                try? await Task.sleep(for: NewContact.highlightRest)
                guard !Task.isCancelled else { return }
                withAnimation(PactMotion.effects.animation(reduceMotion: reduceMotion)) {
                    highlighted = nil
                }
            }
        }
    }
}
