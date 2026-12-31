// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactDesign
    import SwiftUI

    enum RemoteStep: String {
        case start = ""
        case plan, offer, reply, first, introduction, second, confirm, receipt, saved
        case preview, endorsed, expired, unknown

        init(_ value: String) { self = Self(rawValue: value) ?? .unknown }

        var title: LocalizedStringResource {
            switch self {
            case .plan: requestsText("Choose channels")
            case .offer: requestsText("1/5 · Invitation")
            case .reply: requestsText("1/5 · Reply")
            case .first: requestsText("2/5 · Verification")
            case .introduction: requestsText("3/5 · Introduction")
            case .second, .confirm: requestsText("4/5 · Signature")
            case .receipt: requestsText("5/5 · Confirmation")
            case .saved: requestsText("Saved here")
            case .preview, .endorsed: requestsText("Introduce two people")
            default: requestsText("Remote contact")
            }
        }

        var instruction: LocalizedStringResource {
            switch self {
            case .start:
                requestsText(
                    "Contact checks work at once. Payment, number and account requests open after 24 hours. Family requests need a meeting in person. An invitation lasts 24 hours. Share it privately. It contains your device name, ID and public keys. Private keys stay here. If you turn off the device passcode, even for a short time, your saved contacts and keys are lost and cannot be recovered."
                )
            case .plan:
                requestsText(
                    "Choose two different channels or ask a mutual contact. Pact cannot verify the chat or delivery."
                )
            case .offer:
                requestsText(
                    "Send the invitation. Open the reply here. This device is not verified yet."
                )
            case .reply:
                requestsText(
                    "Send the reply in the same private chat as the invitation. Continue when the other person has opened it."
                )
            case .first:
                requestsText(
                    "Check 1 of 2. Each of you sends your own Pact code. Your two codes are different, and this is expected. Paste the entire message you received."
                )
            case .introduction:
                requestsText(
                    "Return to the original file chat. Each person must send their introduction and open the other file."
                )
            case .second:
                requestsText(
                    "Check 2 of 2. Send your new code in the same verified chat. Paste the new code from the other person."
                )
            case .confirm:
                requestsText("Review the device and the witness. Both devices must sign to finish.")
            case .receipt:
                requestsText(
                    "Contact pending. Exchange signed confirmations in the original file chat. Both people must open the other confirmation."
                )
            case .saved:
                requestsText(
                    "Saved on this device as a remote contact. Ask if the other person saved you too."
                )
            case .preview:
                requestsText(
                    "Both devices match your in-person contacts. Sign only if you know both people and they asked you to introduce them."
                )
            case .endorsed:
                requestsText(
                    "Send this signed introduction to both people. Each must select you as the witness."
                )
            case .expired: requestsText("This invitation expired. Start again.")
            case .unknown:
                requestsText(
                    "Cannot verify this step. Check the file, step, and selected contact. If the code from the other person does not pass the check, stop and contact them independently."
                )
            }
        }

        var filename: String {
            switch self {
            case .offer: "Pact-Invite"
            case .reply, .first: "Pact-Reply"
            case .introduction, .second, .confirm: "Pact-Introduction"
            case .receipt, .saved: "Pact-Confirmation"
            case .endorsed: "Pact-Endorsement"
            default: "Pact"
            }
        }

        var send: LocalizedStringResource {
            switch self {
            case .offer: requestsText("Send invitation")
            case .reply, .first: requestsText("Send reply")
            case .introduction, .second, .confirm: requestsText("Send introduction file")
            case .receipt: requestsText("Send signed confirmation")
            case .saved: requestsText("Send confirmation again")
            case .endorsed: requestsText("Send signed introduction to both people")
            default:
                requestsText(
                    "Cannot verify this step. Check the file, step, and selected contact. If the code from the other person does not pass the check, stop and contact them independently."
                )
            }
        }

        var incoming: LocalizedStringResource? {
            switch self {
            case .offer: requestsText("Open reply")
            case .introduction: requestsText("Open their introduction")
            case .receipt: requestsText("Open their confirmation")
            case .start, .expired: requestsText("Open a .pactinvite file")
            default: nil
            }
        }
    }

    enum RemoteChat: String, CaseIterable, Identifiable {
        case signal = "Signal"
        case telegram = "Telegram"
        case messages = "iMessage"
        case other = "Other"
        case witness = "Witness"

        var id: String { rawValue }

        var label: Text { Text(name) }

        var name: LocalizedStringResource {
            switch self {
            case .telegram: requestsText("Telegram · Secret Chat")
            case .other: requestsText("Another private channel")
            case .witness: requestsText("Ask a mutual contact")
            default: "\(rawValue)"
            }
        }

        var fileGuide: LocalizedStringResource? {
            switch self {
            case .signal:
                requestsText(
                    "Signal · Open the private chat. Tap + and attach the saved Pact file."
                )
            case .telegram:
                requestsText(
                    "Telegram · Open the profile → … → Start Secret Chat. Save the file and attach it inside that secret chat. Selecting Telegram alone does not select a secret chat."
                )
            case .messages:
                requestsText(
                    "iMessage · Use a private iMessage conversation on an Apple device. Stop if it switches to SMS, MMS or RCS."
                )
            default: nil
            }
        }

        var guide: LocalizedStringResource? {
            switch self {
            case .signal:
                requestsText(
                    "Signal · Open the private chat. Tap the name and check the safety number. Use this chat only if you verified it earlier. Stop if it changed. Paste the Pact message, not the Signal number."
                )
            case .telegram:
                requestsText(
                    "Telegram · Use the original secret chat on the same device only if you independently verified the key image before this exchange. A new secret chat or a cloud chat cannot be used for checks."
                )
            case .messages:
                requestsText(
                    "iMessage · On Apple devices open Messages → name → Verify Contact. Both people must have enabled Contact Key Verification and already verified each other. Stop on a warning or a switch to SMS, MMS or RCS."
                )
            default: nil
            }
        }
    }

    struct RemoteGuides: View {
        var chat: RemoteChat?
        var files = false
        @State private var expanded: Bool

        init(chat: RemoteChat? = nil, files: Bool = false, expanded: Bool = false) {
            self.chat = chat
            self.files = files
            self.expanded = expanded
        }

        var body: some View {
            DisclosureGroup(isExpanded: $expanded) {
                if !files {
                    Text(
                        requestsText(
                            "Open the verified chat yourself. Do not follow a link from the invitation. Use this separate chat for both checks. Without one, use a mutual witness or continue later."
                        )
                    )
                }
                ForEach(chat.map { [$0] } ?? RemoteChat.allCases) { item in
                    if let guide = files ? item.fileGuide : item.guide { Text(guide) }
                }
                if files {
                    Text(
                        requestsText(
                            "If Pact is missing from the menu, save the attachment. Return to Contacts, unlock and open the .pactinvite file. Never scan a forwarded QR image."
                        )
                    )
                }
            } label: {
                Text(
                    files
                        ? requestsText("How to send or open a file")
                        : requestsText("How to choose a chat")
                )
            }
        }
    }

    /// The channels that the user selected.
    struct RemotePlanDraft {
        var delivery: RemoteChat?
        var check: RemoteChat?
    }

    struct RemotePlan: View {
        @Binding var draft: RemotePlanDraft
        let choose: (RemoteChat, RemoteChat) -> Void

        var body: some View {
            Section {
                ForEach(RemoteChat.allCases.filter { $0 != .witness }) { chat in
                    choice(chat, selected: draft.delivery) {
                        draft.delivery = chat
                        if draft.check == chat { draft.check = nil }
                    }
                }
            } header: {
                Text(requestsText("Private chat for files"))
            }
            Section {
                ForEach(RemoteChat.allCases.filter { $0 != .other && $0 != draft.delivery }) {
                    chat in
                    choice(chat, selected: draft.check) { draft.check = chat }
                }
                if let guide = draft.check?.guide { Text(guide) }
                if draft.check == .witness {
                    Text(
                        requestsText(
                            "Send this request to someone who checked both devices in person. Ask them to open it with “Introduce two people” and send the signed file to both of you."
                        )
                    )
                }
                Button(requestsText("Use these channels")) {
                    if let delivery = draft.delivery, let check = draft.check {
                        choose(delivery, check)
                    }
                }.buttonStyle(.borderedProminent)
                    .disabled(
                        draft.delivery == nil || draft.check == nil || draft.delivery == draft.check
                    )
                Text(
                    requestsText(
                        "Open the verified chat yourself. Do not follow a link from the invitation. Use this separate chat for both checks. Without one, use a mutual witness or continue later."
                    )
                )
            } header: {
                Text(requestsText("Previously verified chat for codes"))
            }
        }

        private func choice(_ chat: RemoteChat, selected: RemoteChat?, action: @escaping () -> Void)
            -> some View
        {
            Button(action: action) {
                HStack {
                    chat.label
                    Spacer()
                    if selected == chat { Image(systemName: "checkmark") }
                }
            }.accessibilityAddTraits(selected == chat ? .isSelected : [])
        }
    }

    struct RemoteCodeInput {
        private(set) var text = ""
        private(set) var error: LocalizedStringResource?

        mutating func replace(_ input: String, own: String, first: Bool) {
            let prefix = first ? "pact-check1:" : "pact-check2:"
            let bytes = input.utf8
            guard !RemotePanel.codeTooLong(input) else {
                text = ""
                error = requestsText(
                    "This code is too long. Enter only the code from the other person."
                )
                return
            }
            text = input
            if input == own {
                error = requestsText(
                    "This is your code. Ask for the other code. Never send a received code back."
                )
            } else if !input.hasPrefix(prefix) || bytes.count != own.utf8.count
                || !Self.validGroups(input.dropFirst(prefix.count))
            {
                error =
                    first
                    ? requestsText("Paste the complete message that starts with pact-check1:")
                    : requestsText("Paste the complete message that starts with pact-check2:")
            } else {
                error = nil
            }
        }

        private static func validGroups(_ body: Substring) -> Bool {
            body.split(separator: " ", omittingEmptySubsequences: false).allSatisfy {
                $0.utf8.count == 8
                    && $0.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
            }
        }
    }

    /// The input of one check. The user confirms the channel for this code only.
    struct RemoteCheckDraft {
        var input = RemoteCodeInput()
        var verified = false
    }

    struct RemoteCheck: View {
        let first: Bool
        let own: String
        let chat: RemoteChat?
        let peer: String
        @Binding var draft: RemoteCheckDraft
        let compare: (Data) -> Void

        var body: some View {
            Section {
                if let chat {
                    LabeledContent {
                        chat.label
                    } label: {
                        Text(requestsText("Previously verified chat for codes"))
                    }
                }
                Button(first ? requestsText("Send my code 1") : requestsText("Send my code 2")) {
                    SharePresenter.present(own)
                }.buttonStyle(.borderedProminent)
                RemoteGuides(chat: chat)
                codeInput
                Toggle(isOn: $draft.verified) {
                    Text(
                        requestsText(
                            "I received this code in a separate chat that I verified earlier"
                        )
                    )
                }
                if !first {
                    Text(requestsText("Device and fingerprint")).font(.headline)
                    Text(verbatim: peer.inValueOrder()).font(.callout.monospaced())
                    Text(requestsText("Remote · Keys not checked in person"))
                }
                Button(
                    first
                        ? requestsText("Compare the full code")
                        : requestsText("Check and sign as a remote contact")
                ) { compare(Data(draft.input.text.utf8)) }
                .disabled(
                    draft.input.text.isEmpty || draft.input.error != nil || !draft.verified
                )
            }
        }

        @ViewBuilder private var codeInput: some View {
            TextField(text: Binding(get: { draft.input.text }, set: replace), axis: .vertical) {
                Text(requestsText("Code from the other person"))
            }
            .autocorrectionDisabled()
            .textInputAutocapitalization(.never)
            .lineLimit(1...4)
            .sensitiveTextEntry()
            .accessibilityIdentifier("remote.code")
            PasteButton(payloadType: String.self) { values in
                replace(values.count == 1 ? values[0] : "")
            }
            if let error = draft.input.error {
                Text(error).foregroundStyle(.red).accessibilityIdentifier("remote.code.error")
            }
        }

        private func replace(_ value: String) {
            if value != draft.input.text { draft.verified = false }
            draft.input.replace(value, own: own, first: first)
        }
    }
#endif
