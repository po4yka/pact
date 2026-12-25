// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import SwiftUI

/// The contacts and requests before the unlock.
struct LockedDirectory: View {
    let model: SavedInbox
    /// Opens the history after an unknown outcome, with the reference of its record.
    let openHistory: (Data?) -> Void

    /// The failure of an unlock or the reason of a lock replaces the sentence and keeps the title.
    /// The screen stays during the system prompt, with the button disabled.
    var body: some View {
        ScrollView {
            StatePrompt(
                .locked,
                title: requestsText("Contacts and requests are locked"),
                message: model.failure
                    ?? requestsText(
                        "Unlock them to pair with your first contact or to open saved ones."
                    )
            ) {
                VStack(spacing: 24) {
                    #if DEBUG
                        waitingFile
                    #endif
                    unlockButton
                }
            }
            .padding(.horizontal, 32)
            .padding(.vertical, 24)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .background(Color(uiColor: .systemGroupedBackground))
        .onChange(of: model.failure) { _, failure in
            guard let failure else { return }
            AccessibilityNotification.Announcement(String(localized: failure)).post()
        }
    }

    #if DEBUG
        @ViewBuilder private var waitingFile: some View {
            if model.pending != nil || model.invitation != nil {
                Text(requestsText("Unlock to review the file."))
            }
            FileWaitingNote(directory: model)
            if model.invalidFile { Text(requestsText("Could not open the Pact file.")) }
        }
    #endif

    private var unlockButton: some View {
        let check = model.checkHistoryAfterUnlock
        let reference = model.historyRef
        return Button {
            Task {
                await model.update(.list)
                if check, model.snapshot != nil, model.inbox == nil { openHistory(reference) }
            }
        } label: {
            Text(
                check
                    ? requestsText("Unlock and check history")
                    : requestsText("Unlock contacts and requests")
            )
            .font(.title3.bold())
        }
        .promptAction()
    }
}

/// The first section of the directory until the first contact.
struct EmptyDirectory: View {
    let pair: () -> Void

    var body: some View {
        Section {
            StatePrompt(
                .noContacts,
                title: requestsText("No contacts yet"),
                message: requestsText("Pair with a contact in person to send and receive requests.")
            ) {
                Button(action: pair) {
                    Text(requestsText("Pair with a contact")).font(.title3.bold())
                }
                .promptAction()
            }
            .padding(.vertical, 24)
            .listRowBackground(Color.clear)
        }
    }
}

extension View {
    /// The one filled button of a locked or empty screen.
    fileprivate func promptAction() -> some View {
        buttonStyle(.borderedProminent).controlSize(.large).systemAccent()
    }
}
