// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

/// The confirmation before this phone signs. It names the other phone, the
/// contact whose earlier relationship ends, and each permitted request. The
/// phone that started comes here two times: the second time, the other phone
/// is verified.
struct PairingReviewStep: View {
    let model: PairingModel
    let progress: PairingProgress
    let titleFocused: AccessibilityFocusState<Bool>.Binding

    var body: some View {
        PairingPage {
            PairingCard {
                Text(requestsText("Add this contact?"))
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityFocused(titleFocused)
                    .accessibilityIdentifier("pairing.title")
                PairingNoticeText(notice: model.notice)
                PairingPeerName(progress: progress)
                Text(
                    requestsText(
                        "Is this the name of the person in front of you? If not, close the pairing."
                    )
                )
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("pairing.review.name")
                if let name = progress.replacedName {
                    PairingEffect(name: name, blocks: progress.blocksReplaced)
                }
                PairingKeyNoteText(note: progress.keyNote)
                Text(
                    requestsText(
                        "Continue only if you scanned the codes directly from the phone of the person in front of you."
                    )
                )
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("pairing.review.person")
            }
            .foregroundStyle(Color(uiColor: .label))
            PairingRights(permissions: progress.permissions)
                .foregroundStyle(Color(uiColor: .label))
            Text(requestsText("Confirmations on this phone: \(progress.prompts)"))
                .foregroundStyle(Color(uiColor: .label))
                .accessibilityIdentifier("pairing.review.prompts")
            PairingButton(
                title: requestsText("Confirm the pairing"),
                prominent: true,
                identifier: "pairing.review.confirm"
            ) { Task { await model.confirm() } }
            .disabled(model.busy)
        }
    }
}

/// Each request that the pairing permits, for both phones. A clock marks a request
/// that allows an answer within 24 hours, and one line below says what it means, so
/// that the list stays on one screen.
private struct PairingRights: View {
    let permissions: [PairingPermission]

    private var replyNote: Text { Text(requestsText("An answer within 24 hours is possible")) }

    var body: some View {
        PairingCard {
            Text(
                requestsText(
                    "You can send each other these requests. Each answer needs a confirmation on the phone that answers."
                )
            )
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityIdentifier("pairing.review.rights")
            Divider()
            VStack(alignment: .leading, spacing: 6) {
                ForEach(permissions, id: \.intent) { permission in
                    HStack(alignment: .firstTextBaseline) {
                        Text(permission.intent.title).font(.headline)
                        Spacer()
                        if permission.deferred {
                            Image(systemName: "clock").accessibilityLabel(replyNote)
                        }
                    }
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityElement(children: .combine)
                }
            }
            if permissions.contains(where: \.deferred) {
                HStack(alignment: .firstTextBaseline) {
                    Image(systemName: "clock").accessibilityHidden(true)
                    replyNote
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("pairing.review.replyNote")
                }
                .font(.subheadline)
            }
        }
    }
}

/// What this pairing changes for the biometric key of the other phone (ADR-054).
private struct PairingKeyNoteText: View {
    let note: PairingKeyNote?

    var body: some View {
        if let note {
            Text(text(note))
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("pairing.review.biometricKey")
            if note != .reported {
                Text(requestsText("Confirm only when the two phones are side by side."))
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func text(_ note: PairingKeyNote) -> LocalizedStringResource {
        switch note {
        case .reported: requestsText("This phone reports a biometric key.")
        case .new: requestsText("This phone has a new biometric key.")
        case .removed: requestsText("This phone reports no biometric key.")
        }
    }
}

/// The name in the offer of the other phone, and whether its keys are checked. Before that, a
/// person between the two phones can change the name.
struct PairingPeerName: View {
    let progress: PairingProgress

    var body: some View {
        if let name = progress.peerName?.isolated {
            Text(
                progress.peerVerified
                    ? requestsText("Pact checked the keys of the phone “\(name)”.")
                    : requestsText(
                        "The other phone gave the name “\(name)”. Pact has not checked its keys yet."
                    )
            )
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityIdentifier(
                progress.peerVerified ? "pairing.name.verified" : "pairing.name"
            )
        }
    }
}

/// Why the same step is on the screen again.
struct PairingNoticeText: View {
    let notice: PairingNotice?

    var body: some View {
        if let notice {
            Label {
                Text(text(notice)).fixedSize(horizontal: false, vertical: true)
            } icon: {
                Image(systemName: "exclamationmark.triangle").accessibilityHidden(true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .foregroundStyle(Color(uiColor: .label))
            .accessibilityIdentifier("pairing.notice")
        }
    }

    private func text(_ notice: PairingNotice) -> LocalizedStringResource {
        switch notice {
        case .code:
            requestsText(
                "This code does not fit this step. Scan the code that the other phone shows now."
            )
        case .person:
            requestsText(
                "Pact cannot use this code with the selected answer. Check who you are pairing with, then scan the first code again."
            )
        case .offer:
            requestsText(
                "This code does not fit this step or your answer. Scan the code that the other phone shows now. If you see this message again, close the pairing, check who you are pairing with, and start again."
            )
        case .refused:
            requestsText(
                "Pact cannot start a pairing with this answer. The contact is part of a link between two phones, or this phone has no space for one more contact. Select another answer, or remove a contact first."
            )
        case .cancelled:
            requestsText("The system prompt was canceled. Try again when you are ready.")
        case .biometricKeyEnded: biometricKeyEndedText
        case .biometricCheckFailed:
            requestsText("The device could not confirm your identity. Try again.")
        case .biometricKeyLocked: ApprovalError.lockedOut.journalMessage
        case .biometricKeyBlocked:
            requestsText(
                "Pact cannot use Face ID or Touch ID now. Check in Settings that it is set up and that Pact may use it, then try again."
            )
        case .biometricKeyUnreadable:
            requestsText(
                "Pact cannot read the biometric key now and does not know why. Try again later."
            )
        }
    }
}
