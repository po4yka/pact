// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import PactHandover
    import SwiftUI

    /// The contact whose route a received capsule names (ADR-051).
    enum SenderMatch: Equatable {
        case searching
        case unknown
        case contact(Data)
    }

    struct Arrival: Equatable {
        var file: Data?
        var invalid = false
        var second = false
    }

    extension SavedInbox {
        /// The saved contact that the route names. Only the core can verify that this contact sent
        /// the capsule.
        var sender: SavedContact? {
            guard case .contact(let id) = senderMatch else { return nil }
            return snapshot?.contacts.first { $0.id == id }
        }

        /// True when a key change or the trust policy pauses the requests of the sender.
        var senderPaused: Bool {
            guard let sender else { return false }
            return trust.paused(sender) || snapshot?.rotating(sender) == true
        }

        /// True while a capsule waits for the lookup of its contact.
        var needsSender: Bool {
            guard let pending, !pending.revocation, senderMatch == nil else { return false }
            return snapshot != nil && canSwitch
        }

        /// True when the contact of the waiting capsule is open, so the user can start the check.
        var senderSelected: Bool {
            guard let sender else { return false }
            return inbox?.selectedContact?.id == sender.id
        }

        /// True when the user removed or revoked the contact while its capsule waited.
        private var senderRemoved: Bool {
            guard case .contact = senderMatch else { return false }
            return snapshot != nil && sender == nil
        }

        /// Why the user cannot check the waiting capsule.
        var senderNotice: LocalizedStringResource? {
            if senderMatch == .unknown || senderRemoved { return noMatchReason }
            guard senderPaused else { return nil }
            return requestsText(
                "Requests with this contact are paused. You cannot send requests or check files for this contact."
            )
        }

        /// What the list shows at its top: a file, a message, or the reason why a file did not open.
        var arrival: Arrival? {
            let arrival = Arrival(
                file: pending?.packet ?? invitation,
                invalid: invalidFile,
                second: fileWaiting
            )
            return arrival == Arrival() ? nil : arrival
        }

        /// The row that the user must see while a file or a message waits. A change of the value
        /// scrolls the list.
        var waitingRow: String? {
            guard let pending else {
                if invitation == nil { return nil }
                return fileWaiting ? FileWaitingNote.row : RemoteEntry.invitation
            }
            if fileWaiting { return FileWaitingNote.row }
            if pending.revocation { return FileActions.revocation }
            if senderNotice != nil { return SenderRows.notice }
            return sender == nil ? nil : SenderRows.contact
        }

        /// Selects the contact that the capsule names. The user must still start the check. A draft
        /// or a send screen stays open, and the user selects the contact after it.
        func findSender() async {
            guard needsSender, let packet = pending?.packet else { return }
            senderMatch = .searching
            let result = await readOperation(.sender(packet))
            guard pending?.packet == packet, senderMatch == .searching else { return }
            guard case .sender(let id) = result else {
                pending = nil
                invalidFile = true
                return
            }
            senderMatch = id.map(SenderMatch.contact) ?? .unknown
            guard let sender, !senderPaused, !senderSelected, canSwitch,
                inbox.map({ $0.route == .inbox && !$0.drafting }) ?? true
            else { return }
            await update(.select(sender.id))
        }

        /// Keeps the capsule of a pasted text for the lookup. Returns false when there is none.
        func receive(text: String?) -> Bool {
            guard snapshot != nil, let capsule = text.flatMap(CapsuleText.decode) else {
                return false
            }
            keep(capsule)
            return true
        }

        private func keep(_ capsule: Data) {
            receive(bytes: try? TrialTransfer.file(capsule, revocation: false))
        }

        /// Opens a pasted text for the selected contact.
        func paste(_ text: String?, in inbox: InboxModel) async {
            guard let capsule = text.flatMap(CapsuleText.decode) else {
                return await inbox.paste(text)
            }
            await open(capsule, in: inbox)
        }

        /// Opens a pasted or scanned capsule for the selected contact. A capsule of another contact
        /// never goes to this one: it waits until the user sees its contact. A capsule without a
        /// match does not go to the core, whose refusal looks like a failure of the open request.
        func open(_ capsule: Data, in inbox: InboxModel) async {
            invalidFile = false
            inbox.message = nil
            guard case .sender(let id) = await readOperation(.sender(capsule)) else {
                if self.inbox === inbox { invalidFile = true }
                return
            }
            guard self.inbox === inbox, canSwitch, inbox.route == .inbox else {
                return keep(capsule)
            }
            guard let id else {
                inbox.message = .noMatch
                return
            }
            guard id == inbox.selectedContact?.id else { return keep(capsule) }
            await inbox.verify(capsule)
        }
    }

    /// Starts the lookup from the host, because a list makes only the rows that are visible.
    struct SenderLookup: ViewModifier {
        let directory: SavedInbox
        let showRequests: (() -> Void)?

        func body(content: Content) -> some View {
            content
                .onChange(of: directory.needsSender, initial: true) { _, needed in
                    if needed { Task { await directory.findSender() } }
                }
                .onChange(of: directory.senderSelected) { _, selected in
                    if selected { showRequests?() }
                }
        }
    }

    /// Scrolls the list to the waiting file or message and to the message of the inbox. They are at
    /// the top, and the user can paste at the end of a long list.
    struct WaitingRowScroll: ViewModifier {
        let directory: SavedInbox?
        var message: InboxMessage?

        func body(content: Content) -> some View {
            ScrollViewReader { proxy in
                content
                    .task(id: directory?.waitingRow) {
                        guard let row = directory?.waitingRow else { return }
                        proxy.scrollTo(row, anchor: .center)
                    }
                    .task(id: message) {
                        guard message != nil else { return }
                        proxy.scrollTo(InboxScreen.messageRow, anchor: .center)
                    }
            }
        }
    }

    /// The contact of the waiting capsule and the check that the user starts.
    struct SenderRows: View {
        static let notice = "inbox.senderNotice"
        static let contact = "inbox.sender"
        let directory: SavedInbox
        let inbox: InboxModel?

        var body: some View {
            if let contact = directory.sender {
                if let alias = contact.localAlias { Text(verbatim: alias).font(.headline) }
                Text(verbatim: contact.name).font(.headline).id(Self.contact)
                Text(verbatim: contact.fingerprint.inValueOrder()).font(.caption.monospaced())
                if directory.senderPaused {
                    notice
                } else if let inbox, inbox.selectedContact?.id == contact.id {
                    Text(
                        requestsText(
                            "This message names your pairing with this contact. Pact has not verified the sender yet. This check does not sign an answer."
                        )
                    )
                    Button(requestsText("Check message")) {
                        Task { await directory.verify(inbox) }
                    }
                    .accessibilityIdentifier("inbox.verifyFile")
                } else {
                    Text(requestsText("Select a paired device to verify the file."))
                }
            } else if directory.senderNotice != nil {
                notice
            } else {
                ProgressView()
            }
        }

        @ViewBuilder private var notice: some View {
            if let text = directory.senderNotice {
                Text(text).id(Self.notice).accessibilityIdentifier(Self.notice)
            }
        }
    }
#endif
