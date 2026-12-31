// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

/// The open request of the contact, the request of this device and the answer to send, each as a
/// card in its own section.
struct InboxCards: View {
    let model: InboxModel
    let directory: SavedInbox?
    let contact: String
    let now: Date?
    /// Asks before it closes or removes the request.
    let onCancel: () -> Void

    var body: some View {
        if directory == nil, model.incoming == nil, !model.outgoing, !model.answer {
            Section {
                Text(requestsText("No requests."))
                    .accessibilityIdentifier("inbox.empty")
            }
        }
        if let incoming = model.incoming {
            Section {
                incomingCard(incoming)
            } header: {
                CardsTitle(title: requestsText("Waiting for your answer"))
            }
        }
        if model.outgoing {
            Section {
                outgoingCard
            } header: {
                WhileOpen(deadline: model.outgoingDeadline, now: now) { open in
                    if open { CardsTitle(title: requestsText("Waiting for an answer")) }
                }
            }
        }
        if model.answer {
            Section {
                answerCard
            } header: {
                CardsTitle(title: requestsText("Ready to send"))
            }
        }
    }
}

extension InboxCards {
    func incomingCard(_ incoming: ApprovalReview) -> some View {
        let headline = incoming.terms.intent.headline(contact, incoming: true)
        return RequestCard(direction: .received, headline: headline) {
            DeadlineText(
                expiresAt: incoming.expiresAt,
                freshness: incoming.freshness,
                now: now
            )
        } actions: {
            Button {
                Task { await model.openIncoming() }
            } label: {
                CardButtonTitle(title: requestsText("Review the request")).font(.headline)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .accessibilityLabel(spoken(requestsText("Review the request"), headline))
            .accessibilityIdentifier("inbox.incoming")
            cancelButton
        }
    }

    private var outgoingCard: some View {
        let headline = model.outgoingIntent.headline(contact, incoming: false)
        return WhileOpen(deadline: model.outgoingDeadline, now: now) { open in
            RequestCard(direction: .sent, headline: headline) {
                if let deadline = model.outgoingDeadline {
                    DeadlineText(
                        expiresAt: deadline.expiresAt,
                        freshness: deadline.freshness,
                        now: now
                    )
                }
            } actions: {
                if open {
                    Text(
                        requestsText(
                            "No answer yet. When you get it, paste it or open its file in Requests."
                        )
                    )
                    .font(.subheadline)
                    .foregroundStyle(Color(uiColor: .label))
                    sendButton(.request, headline: headline, identifier: "inbox.outgoing")
                }
                if model.incoming == nil { cancelButton }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("inbox.outgoing")
    }

    private var answerCard: some View {
        let headline = requestsText("Your answer to \(contact)")
        return RequestCard(direction: .answered, headline: headline) {
        } actions: {
            sendButton(.answer, headline: headline, identifier: "inbox.answer")
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("inbox.answer")
    }

    /// Only a saved inbox can remove a request.
    @ViewBuilder private var cancelButton: some View {
        if directory != nil {
            Button(role: .destructive, action: onCancel) {
                CardButtonTitle(title: model.cancelAction)
                    .frame(minHeight: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.borderless)
            .accessibilityIdentifier("inbox.cancel")
        }
    }

    @ViewBuilder
    private func sendButton(
        _ kind: SendKind,
        headline: LocalizedStringResource,
        identifier: String
    ) -> some View {
        if model.canResend(kind) {
            let action =
                kind == .request
                ? requestsText("Send this request") : requestsText("Send this answer")
            Button {
                model.send(kind)
            } label: {
                CardButtonTitle(title: action).font(.headline)
            }
            .buttonStyle(.bordered)
            .controlSize(.large)
            .tint(Color(uiColor: .label))
            .accessibilityLabel(spoken(action, headline))
            .accessibilityIdentifier("\(identifier).sendAgain")
        }
    }

    /// The action and its request, because the inbox can have more than one card.
    private func spoken(_ action: LocalizedStringResource, _ headline: LocalizedStringResource)
        -> Text
    {
        Text("\(String(localized: action)). \(String(localized: headline))")
    }
}
