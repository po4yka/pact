// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

/// The direction of a request or an answer. It says nothing about the delivery: Pact cannot know
/// whether the other phone has the file.
enum RequestDirection: String {
    case received = "arrow.down.left"
    case sent = "arrow.up.right"
    case answered = "arrowshape.turn.up.left"
}

/// A request or an answer of the inbox: the direction, the title, the deadline and the actions.
struct RequestCard<Status: View, Actions: View>: View {
    let direction: RequestDirection
    let headline: LocalizedStringResource
    @ViewBuilder let status: Status
    @ViewBuilder let actions: Actions
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 12) {
                if !textSize.isAccessibilitySize { tile }
                VStack(alignment: .leading, spacing: 4) {
                    Text(headline).font(.headline)
                    status.font(.subheadline)
                }
                .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            }
            .foregroundStyle(Color(uiColor: .label))
            .accessibilityElement(children: .combine)
            actions
        }
        .padding(.vertical, 4)
        .fixedSize(horizontal: false, vertical: true)
        .buttonBorderShape(textSize.isAccessibilitySize ? .roundedRectangle : .automatic)
    }

    private var tile: some View {
        Image(systemName: direction.rawValue)
            .font(.title3)
            .flipsForRightToLeftLayoutDirection(true)
            .frame(width: 48, height: 48)
            .background(Color(uiColor: .systemGroupedBackground), in: .rect(cornerRadius: 12))
            .accessibilityHidden(true)
    }
}

/// The title of a section of cards.
struct CardsTitle: View {
    let title: LocalizedStringResource

    var body: some View {
        Text(title).foregroundStyle(Color(uiColor: .label))
    }
}

/// The title of a card button, over the full width of the card.
struct CardButtonTitle: View {
    let title: LocalizedStringResource

    var body: some View {
        Text(title)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
    }
}

/// Shows `content` for a request that this device sent, and again when its deadline passes. After
/// the deadline nobody waits, and a new send is too late.
struct WhileOpen<Content: View>: View {
    let deadline: SentDeadline?
    let now: Date?
    @ViewBuilder let content: (Bool) -> Content

    var body: some View {
        if let deadline {
            TimelineView(.explicit([.distantPast, deadline.expiresAt])) { context in
                content(now ?? context.date < deadline.expiresAt)
            }
        } else {
            content(true)
        }
    }
}
