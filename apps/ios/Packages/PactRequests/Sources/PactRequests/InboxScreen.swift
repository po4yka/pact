// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
#if DEBUG
    import PactDesign
#endif
import SwiftUI

/// The inbox of the requests area: the open request of the contact, the
/// request of this device that waits, and the answer to send. With one
/// operation at a time, each kind has one row at most.
///
/// The navigation bar does not collapse, and the tab bar stays visible.
struct InboxScreen: View {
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
        @State private var confirmingDeferred = false
    #endif
    @State private var confirmingEnd = false

    @Environment(\.dynamicTypeSize) private var textSize

    private var label: String {
        model.selectedContact?.name ?? String(localized: requestsText("Paired device"))
    }

    var body: some View {
        List {
            selection
            if let message = model.message {
                Section {
                    Text(text(of: message))
                        .accessibilityIdentifier("inbox.message")
                }
            }
            if model.hasContact {
                rows
                #if DEBUG
                    if !paused {
                        actions
                        if let directory { FileActions(directory: directory, inbox: model) }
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
        .safeAreaInset(edge: .bottom) { endSessionButton }
        .toolbar {
            if let directory { LockJournal(model: directory) }
        }
        .disabled(directory?.busy == true)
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
            AccessibilityNotification.Announcement(String(localized: text(of: message))).post()
        }
        .confirmationDialog(
            Text(requestsText("Cancel this request locally?")),
            isPresented: $cancelling
        ) {
            Button(requestsText("Cancel request locally"), role: .destructive) {
                Task {
                    guard let directory, directory.inbox === model else { return }
                    await directory.update(.cancel)
                }
            }
        } message: {
            Text(requestsText("The other device will not receive a cancellation."))
        }
        .sheet(item: $payment) { editor in
            if let payments = model.payments, model.hasContact {
                PaymentForm(editor: editor, model: model, contact: label, session: payments) {
                    if payment === editor { payment = nil }
                }
            }
        }
        .onChange(of: model.hasContact) { _, hasContact in
            guard !hasContact else { return }
            payment = nil
            #if DEBUG
                proposal = nil
            #endif
        }
        #if DEBUG
            .sheet(isPresented: $confirmingDeferred) {
                if let directory, directory.inbox === model, let contact = model.selectedContact {
                    ConfirmationSheet(
                        title: requestsText("Allow 24 hours to reply"),
                        message: replyWindowWarning,
                        detail: contact.name.isolated + " · " + contact.fingerprint,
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
            .sheet(item: $proposal) { editor in
                if let directory, directory.inbox === model {
                    ActionForm(editor: editor, model: model, directory: directory) {
                        if proposal === editor { proposal = nil }
                    }
                }
            }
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

    @ViewBuilder private var endSessionButton: some View {
        if onEndSession != nil, model.hasSessionState {
            Button {
                confirmingEnd = true
            } label: {
                Text(requestsText("End session"))
                    .font(.body)
                    .multilineTextAlignment(.center)
                    .foregroundStyle(Color(uiColor: .label))
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .padding(.vertical, 2)
                    .background(Color(uiColor: .secondarySystemGroupedBackground), in: Capsule())
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("inbox.endSession")
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 20)
            .background(Color(uiColor: .systemGroupedBackground))
        }
    }

    @ViewBuilder private var selection: some View {
        if let directory {
            Section {
                Button(requestsText("All contacts and history")) {
                    Task {
                        guard directory.inbox === model else { return }
                        await directory.update(.list)
                    }
                }
                if let selected = model.selectedContact {
                    Text(verbatim: selected.name).font(.headline)
                    RemoteVerificationLabel(method: selected.remote)
                    #if DEBUG
                        ContactTrustLabel(contact: selected, trust: directory.trust)
                    #endif
                    Text(verbatim: selected.fingerprint).font(.caption.monospaced())
                }
                if model.outgoing || model.incoming != nil {
                    Button(requestsText("Cancel request locally"), role: .destructive) {
                        cancelling = true
                    }
                }
            }
        }
    }

    @ViewBuilder private var rows: some View {
        Section {
            if model.incoming == nil, !model.outgoing, !model.answer {
                Text(requestsText("No requests."))
                    .accessibilityIdentifier("inbox.empty")
            }
            if let incoming = model.incoming {
                incomingRow(incoming)
            }
            if model.outgoing {
                row(
                    headline: model.outgoingIntent.headline(label, incoming: false),
                    detail: requestsText("Waiting for an answer"),
                    kind: .request,
                    identifier: "inbox.outgoing"
                )
            }
            if model.answer {
                row(
                    headline: requestsText("Your answer to \(label)"),
                    detail: nil,
                    kind: .answer,
                    identifier: "inbox.answer"
                )
            }
        }
    }

    private func incomingRow(_ incoming: ApprovalReview) -> some View {
        Button {
            Task { await model.openIncoming() }
        } label: {
            incomingLabel(incoming)
        }
        .foregroundStyle(Color(uiColor: .label))
        .accessibilityHint(Text(requestsText("Review the request")))
        .accessibilityIdentifier("inbox.incoming")
    }

    /// The label of the incoming row. VoiceOver reads the chevron as "Forward" if it is not
    /// hidden and the row is not a button.
    func incomingLabel(_ incoming: ApprovalReview) -> some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                Text(
                    incoming.terms.intent.headline(label, incoming: true)
                )
                .font(.headline)
                DeadlineText(
                    expiresAt: incoming.expiresAt,
                    freshness: incoming.freshness,
                    now: now
                )
                .font(.subheadline)
                .foregroundStyle(Color(uiColor: .label))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "chevron.forward")
                .accessibilityHidden(true)
        }
        .contentShape(Rectangle())
    }

    private func row(
        headline: LocalizedStringResource,
        detail: LocalizedStringResource?,
        kind: SendKind,
        identifier: String
    ) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(headline)
                .font(.headline)
            if let detail {
                Text(detail)
                    .font(.subheadline)
                    .foregroundStyle(Color(uiColor: .label))
            }
            if model.canResend(kind) {
                let action =
                    kind == .request
                    ? requestsText("Send request again") : requestsText("Send reply again")
                Button(action) { model.send(kind) }
                    .buttonStyle(.borderless)
                    .accessibilityLabel(
                        Text(
                            "\(String(localized: action)). \(String(localized: headline))"
                        )
                    )
                    .accessibilityIdentifier("\(identifier).sendAgain")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(identifier)
    }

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

    private var permitsProposals: Bool {
        #if DEBUG
            if let contact = model.selectedContact, let directory {
                return !directory.trust.checksOnly(contact)
            }
        #endif
        return model.selectedContact?.remote == nil
    }

    @ViewBuilder private var actions: some View {
        Section {
            if !model.outgoing, model.incoming == nil {
                immediateCheck
                #if DEBUG
                    if directory != nil, model.selectedContact != nil {
                        Button(requestsText("Send a 24-hour contact check")) {
                            confirmingDeferred = true
                        }
                        .accessibilityIdentifier("inbox.deferred")
                    }
                #endif
                if model.payments != nil, permitsProposals {
                    Button(requestsText("Payment request")) { payment = PaymentEditor() }
                        .tint(Color(uiColor: .label))
                        .accessibilityIdentifier("inbox.payment")
                }
                #if DEBUG
                    if directory != nil, permitsProposals {
                        Button(requestsText("Propose an action")) { proposal = ActionEditor() }
                            .accessibilityIdentifier("inbox.action")
                    }
                #endif
            }
            PasteButton(payloadType: String.self) { strings in
                let text = strings.first
                Task { @MainActor in await model.paste(text) }
            }
            .frame(maxWidth: .infinity)
            .listRowBackground(Color.clear)
            .listRowSeparator(.hidden)
            .accessibilityIdentifier("inbox.paste")
        } footer: {
            Text(requestsText("Paste from a message"))
                .foregroundStyle(Color(uiColor: .label))
        }
    }

    private func text(of message: InboxMessage) -> LocalizedStringResource {
        switch message {
        case .failed(let failure): failure.journalMessage
        case .expired:
            requestsText("The request or answer is no longer available.")
        case .nothingUsable:
            requestsText("The clipboard has no Pact request or answer.")
        case .couldNotOpen:
            requestsText("Pact could not open this message. The session with \(label) ended.")
        case .requestFailed:
            requestsText("Pact could not make the request. The session with \(label) ended.")
        }
    }
}

#if DEBUG
    var replyWindowWarning: LocalizedStringResource {
        requestsText(
            "The request stays open for up to 24 hours instead of 5 minutes. After a restart, the time check depends on the device clock."
        )
    }
#endif
