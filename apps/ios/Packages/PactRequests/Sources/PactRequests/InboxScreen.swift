// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

/// The inbox of the requests area: the open request of the contact, the
/// request of this device that waits, and the answer to send. With one
/// operation at a time, each kind has one row at most. A saved contact is
/// above them, and the actions that start or receive a request are below.
///
/// The navigation bar does not collapse, and the tab bar stays visible.
struct InboxScreen: View {
    static let messageRow = "inbox.message"
    let model: InboxModel
    /// The manual end of the trial session. `nil` hides "End session".
    let onEndSession: (() -> Void)?
    /// True when the application gives a camera for the pairing.
    var canPair = false
    var directory: SavedInbox?
    /// A fixed time for snapshot tests. `nil` uses the timeline.
    var now: Date?

    @State private var cancelling = false
    @State private var payment: PaymentEditor?
    #if DEBUG
        @State private var proposal: ActionEditor?
        @State private var details: DetailsEditor?
        @State private var confirmingDeferred = false
    #endif
    @State private var confirmingEnd = false

    @Environment(\.dynamicTypeSize) private var textSize

    private var label: String {
        model.selectedContact?.name ?? String(localized: requestsText("Paired device"))
    }

    var body: some View {
        List {
            #if DEBUG
                WaitingFile(directory: directory, inbox: model)
            #endif
            selection
            messageSection
            if model.hasContact {
                InboxCards(model: model, directory: directory, contact: label, now: now) {
                    cancelling = true
                }
                #if DEBUG
                    if paused {
                        PausedNote()
                    } else {
                        actions
                    }
                #else
                    actions
                #endif
            } else if directory == nil {
                if !textSize.isAccessibilitySize { pairingHint }
                if canPair, model.canPair {
                    Section {
                        PairingButton(
                            title: requestsText("Pair with a contact"),
                            prominent: true,
                            identifier: "inbox.pair"
                        ) { model.startPairing() }
                        .buttonBorderShape(
                            textSize.isAccessibilitySize ? .roundedRectangle : .automatic
                        )
                    }
                }
                if textSize.isAccessibilitySize { pairingHint }
            }
        }
        .safeAreaInset(edge: .bottom) {
            if onEndSession != nil, model.hasSessionState {
                EndSessionButton { confirmingEnd = true }
            }
        }
        .toolbar {
            if let directory {
                ToolbarItem(placement: .topBarLeading) { backButton(directory) }
                LockJournal(model: directory)
            }
        }
        .disabled(directory?.busy == true)
        .accessibilityAction(.escape) {
            if let directory, !directory.busy { showList(directory) }
        }
        .task(id: model.route == .inbox ? model.incoming?.expiresAt : nil) {
            guard model.route == .inbox, let deadline = model.incoming?.expiresAt else { return }
            if let now {
                model.expireIncomingIfNeeded(at: now)
                return
            }
            await ClockSchedule.run(
                updates: { RequestFlowView.failureUpdates(until: deadline, from: $0) },
                clockChanges: ClockSchedule.clockChanges(),
                publish: { model.expireIncomingIfNeeded(at: $0) }
            )
        }
        .onChange(of: model.incoming == nil && !model.outgoing) { _, empty in
            if empty { cancelling = false }
        }
        .navigationTitle(Text(requestsText("Requests")))
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: model.message) { _, message in
            guard let message else { return }
            let text = message.text(contact: label, selected: model.selectedContact != nil)
            AccessibilityNotification.Announcement(String(localized: text)).post()
        }
        .confirmationDialog(
            Text(model.cancelTitle),
            isPresented: $cancelling
        ) {
            Button(model.cancelAction, role: .destructive) {
                Task {
                    guard let directory, directory.inbox === model else { return }
                    await directory.update(.cancel)
                }
            }
        } message: {
            Text(model.cancelEffect)
        }
        .sheet(item: $payment) { editor in
            if let payments = model.payments, model.hasContact {
                PaymentForm(
                    editor: editor,
                    model: model,
                    contact: label,
                    session: payments,
                    directory: directory
                ) {
                    if payment === editor { payment = nil }
                }
            }
        }
        .onChange(of: model.hasContact) { _, hasContact in
            guard !hasContact else { return }
            payment = nil
            #if DEBUG
                proposal = nil
                details = nil
            #endif
        }
        #if DEBUG
            .sheet(isPresented: $confirmingDeferred) {
                if let directory, directory.inbox === model, let contact = model.selectedContact {
                    ConfirmationSheet(
                        title: requestsText("Allow 24 hours to reply"),
                        message: replyWindowWarning,
                        detail: contact.name.isolated + " · " + contact.fingerprint.inValueOrder(),
                        action: requestsText("Send a 24-hour contact check"),
                        destructive: false,
                        identifier: "inbox.deferredConfirmation"
                    ) {
                        Task {
                            guard directory.inbox === model, contact.id == model.selectedContact?.id
                            else { return }
                            await model.sendDeferred()
                        }
                    }
                    .privacyCover()
                }
            }
            .onChange(of: payment != nil || proposal != nil || details != nil) { _, open in
                model.drafting = open
            }
            .sheet(item: $details) { editor in
                if let directory, directory.inbox === model, model.hasContact {
                    DetailsForm(
                        editor: editor,
                        model: model,
                        directory: directory,
                        contact: label
                    ) {
                        if details === editor { details = nil }
                    }
                }
            }
            .sheet(item: $proposal) { editor in
                if let directory, directory.inbox === model {
                    ActionForm(editor: editor, model: model, directory: directory) {
                        if proposal === editor { proposal = nil }
                    }
                }
            }
            .modifier(WaitingRowScroll(directory: directory, message: model.message))
        #endif
        .sheet(isPresented: $confirmingEnd) {
            ConfirmationSheet(
                title: requestsText("End the session?"),
                message: requestsText(
                    "Pact forgets the paired device and the open requests. To continue, pair again."
                ),
                action: requestsText("End session"),
                destructive: true,
                identifier: "inbox.endConfirmation"
            ) {
                onEndSession?()
            }
        }
    }

    @ViewBuilder private var messageSection: some View {
        if let message = model.message {
            Section {
                Text(message.text(contact: label, selected: model.selectedContact != nil))
                    .id(Self.messageRow)
                    .accessibilityIdentifier(Self.messageRow)
            }
        }
    }

    @ViewBuilder private var selection: some View {
        if let directory, let selected = model.selectedContact {
            Section { ContactCard(contact: selected) }
            ContactStatusSection(contact: selected, model: directory)
        }
    }

    /// The inbox is the root of its stack, so the system gives no back button.
    private func backButton(_ directory: SavedInbox) -> some View {
        Button {
            showList(directory)
        } label: {
            Label {
                Text(requestsText("All contacts and history"))
            } icon: {
                Image(systemName: "chevron.backward")
            }
        }
        .accessibilityInputLabels([
            Text(requestsText("Back")), Text(requestsText("All contacts and history")),
        ])
        .accessibilityIdentifier("inbox.back")
    }

    private func showList(_ directory: SavedInbox) {
        Task {
            guard directory.inbox === model else { return }
            await directory.update(.list)
        }
    }
}

extension InboxScreen {
    private var immediateCheck: some View {
        Button {
            Task { await model.sendContactCheck() }
        } label: {
            Text(requestsText("Send a contact check"))
                .font(.title3.bold())
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        .listRowBackground(Color.clear)
        .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 8, trailing: 0))
        .listRowSeparator(.hidden)
        .accessibilityIdentifier("inbox.sendContactCheck")
    }
}

extension InboxScreen {
    private var pairingHint: some View {
        Section {
        } footer: {
            Text(
                canPair && model.canPair && textSize.isAccessibilitySize
                    ? requestsText("Meet in person to pair your phones.")
                    : requestsText("Pair with a contact in person to send and receive requests.")
            )
            .font(.body)
            .foregroundStyle(Color(uiColor: .label))
            .accessibilityIdentifier("inbox.noContact")
        }
    }

    #if DEBUG
        private var paused: Bool {
            guard let contact = model.selectedContact, let directory else { return false }
            return directory.trust.paused(contact)
        }
    #endif

    /// True when the core offers `kind` with the selected contact now.
    private func opened(_ kind: ApprovalIntent) -> Bool {
        model.selectedContact?.requestKinds.contains(kind) == true
    }

    private var permitsProposals: Bool {
        #if DEBUG
            if let contact = model.selectedContact, let directory {
                return !directory.trust.checksOnly(contact)
            }
        #endif
        return model.selectedContact?.remote == nil
    }

    @ViewBuilder private var actions: some View {
        let idle = !model.outgoing && model.incoming == nil
        if model.preparing || idle {
            Section {
                if model.preparing { PreparingRequest() }
                if idle {
                    immediateCheck
                    ContactCheckNote()
                }
            }
        }
        if idle, hasOtherRequests {
            Section {
                otherRequests
            } header: {
                CardsTitle(title: requestsText("Other requests"))
            }
        }
        Section {
            receiveRows
        } header: {
            CardsTitle(title: requestsText("Receive a request or an answer"))
        }
    }

    private var hasOtherRequests: Bool {
        #if DEBUG
            if directory != nil { return true }
        #endif
        return model.payments != nil && (permitsProposals || opened(.claimConfirmation))
    }

    @ViewBuilder private var otherRequests: some View {
        #if DEBUG
            if directory != nil {
                requestRow(requestsText("Send a 24-hour contact check"), symbol: "clock") {
                    confirmingDeferred = true
                }
                .accessibilityIdentifier("inbox.deferred")
            }
        #endif
        if model.payments != nil, permitsProposals || opened(.claimConfirmation) {
            requestRow(requestsText("Payment request"), symbol: "banknote") {
                payment = PaymentEditor()
            }
            .accessibilityIdentifier("inbox.payment")
        }
        #if DEBUG
            if directory != nil, opened(.detailsConfirmation) {
                requestRow(
                    requestsText("Ask to confirm a number or account"),
                    symbol: "person.text.rectangle"
                ) {
                    details = DetailsEditor()
                }
                .accessibilityIdentifier("inbox.details")
            }
            if directory != nil, model.payments != nil, opened(.paymentOpinion) {
                requestRow(requestsText("Ask for a payment opinion"), symbol: "questionmark.bubble")
                {
                    payment = PaymentEditor(opinion: true)
                }
                .accessibilityIdentifier("inbox.opinion")
            }
            if directory != nil, permitsProposals {
                requestRow(requestsText("Ask for approval"), symbol: "checklist") {
                    proposal = ActionEditor()
                }
                .accessibilityIdentifier("inbox.action")
            }
        #endif
        if let opens = model.selectedContact?.opensAt { OpensAtNote(opens: opens) }
    }

    @ViewBuilder private var receiveRows: some View {
        pasteRow
        #if DEBUG
            if let directory, directory.pending == nil {
                FileActions(directory: directory, inbox: model)
                    .tint(Color(uiColor: .label))
            }
        #endif
    }

    private func requestRow(
        _ title: LocalizedStringResource,
        symbol: String,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            SymbolRow(symbol: symbol) { Text(title) }
        }
        .tint(Color(uiColor: .label))
    }

    private var pasteRow: some View {
        PasteRow(title: requestsText("Paste from a message"), identifier: "inbox.paste") { text in
            #if DEBUG
                if let directory { return await directory.paste(text, in: model) }
            #endif
            await model.paste(text)
        }
    }
}
