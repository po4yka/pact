// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

struct PracticePage<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20, content: content)
                .frame(maxWidth: 640)
                .padding(20)
                .frame(maxWidth: .infinity)
        }
        .background(Color(uiColor: .systemGroupedBackground))
        .buttonStyle(.plain)
        .foregroundStyle(Color(uiColor: .label))
    }
}

struct PracticeGroup<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12, content: content)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .background(
                Color(uiColor: .secondarySystemGroupedBackground),
                in: .rect(cornerRadius: 24)
            )
    }
}

struct PracticeHeader: View {
    @Environment(\.dynamicTypeSize) private var size
    let title: LocalizedStringKey
    let notice: LocalizedStringKey

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            let layout =
                size.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12))
                : AnyLayout(HStackLayout(spacing: 12))
            layout {
                SplitDisc(stage: 0)
                    .frame(width: 52, height: 52)
                    .transaction { transaction in
                        transaction.animation = nil
                        transaction.disablesAnimations = true
                    }
                VStack(alignment: .leading) {
                    Text("Practice").font(.subheadline)
                    Text(title).font(.title2.bold()).fixedSize(horizontal: false, vertical: true)
                        .accessibilityAddTraits(.isHeader)
                }
            }
            Text(notice)
                .font(.body)
                .lineSpacing(3)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.vertical, 6)
    }
}

/// Body text of a practice block. It wraps and uses the full width, so that it is never clipped.
struct PracticeText: View {
    let text: Text
    init(_ key: LocalizedStringKey) { text = Text(key) }
    init(_ text: Text) { self.text = text }

    var body: some View {
        text.frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// The result of one practice answer: the chosen answer and the correct answer, each with a
/// symbol and text. It uses neutral colors only, because a status color is only for a status
/// view (DESIGN.md §2.1). It has no animation (DESIGN.md §2.5).
struct PracticeFeedback<Details: View>: View {
    let chosen: Text
    let correctAnswer: Text
    let correct: Bool
    @ViewBuilder let details: () -> Details

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            PracticeText(correct ? "Correct" : "Check the explanation").font(.headline)
            line(correct ? "checkmark.circle" : "xmark.circle", Text("Your answer: \(chosen)"))
            if !correct {
                line("checkmark.circle", Text("Correct answer: \(correctAnswer)"))
            }
            details()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func line(_ symbol: String, _ text: Text) -> some View {
        Label {
            PracticeText(text)
        } icon: {
            Image(systemName: symbol).accessibilityHidden(true)
        }
    }
}

enum ReplyLesson: CaseIterable {
    case decline, expired, invalid, unknown, approve

    var example: LocalizedStringKey {
        switch self {
        case .decline: "The device signed a refusal. Both signatures are valid."
        case .expired: "The deadline passed before the reply arrived."
        case .invalid: "A signature does not match the expected key."
        case .unknown: "The app closed before it could verify the result of sending a reply."
        case .approve:
            "The device signed an approval. Both signatures and the deadline check passed."
        }
    }

    var answer: LocalizedStringKey {
        switch self {
        case .decline: "Request declined"
        case .expired: "Deadline passed"
        case .invalid: "Reply could not be verified"
        case .unknown: "Outcome unknown"
        case .approve: "Request approved"
        }
    }

    var explanation: LocalizedStringKey {
        switch self {
        case .decline:
            "The signatures confirm who signed the reply. The decision was to decline."
        case .expired:
            "A late reply cannot confirm this request. Start a new check if needed."
        case .invalid:
            "You cannot rely on this reply. Check the keys together in person."
        case .unknown:
            "Check the saved state before you try again. An interruption does not prove that sending failed."
        case .approve:
            "The device approved this request. This does not prove that a payment took place."
        }
    }
}

struct RequestPractice: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var index = 0
    @State private var choice: ReplyLesson?
    @AccessibilityFocusState private var focus: Focus?
    private enum Focus { case prompt, feedback }
    private let examples = ReplyLesson.allCases
    private var current: ReplyLesson { examples[index] }

    var body: some View {
        NavigationStack {
            PracticePage {
                PracticeGroup {
                    PracticeHeader(
                        title: "Read a reply",
                        notice: "Practice only. This exercise sends no requests."
                    )
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Example \(index + 1) of \(examples.count)")
                            .font(.subheadline.monospacedDigit())
                            .contentTransition(reduceMotion ? .identity : .numericText())
                            .animation(reduceMotion ? nil : .smooth(duration: 0.18), value: index)
                        Text(current.example)
                            .font(.headline)
                            .fixedSize(horizontal: false, vertical: true)
                        if choice == nil {
                            Text("What can you conclude?")
                                .font(.body)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityFocused($focus, equals: .prompt)
                }
                if let choice {
                    feedback(choice)
                } else {
                    choices
                }
            }
            .navigationTitle("Requests")
        }
    }

    private var choices: some View {
        PracticeGroup {
            ForEach(
                [ReplyLesson.approve, .decline, .invalid, .expired, .unknown],
                id: \.self
            ) { answer in
                if answer != .approve { Divider() }
                Button {
                    choice = answer
                    focus = .feedback
                } label: {
                    Text(answer.answer)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .contentShape(Rectangle())
                }
            }
        }
    }

    private func feedback(_ choice: ReplyLesson) -> some View {
        PracticeGroup {
            PracticeFeedback(
                chosen: Text(choice.answer),
                correctAnswer: Text(current.answer),
                correct: choice == current
            ) {
                PracticeText(current.explanation)
            }
            .accessibilityElement(children: .combine)
            .accessibilityFocused($focus, equals: .feedback)
            Button {
                self.choice = nil
                index = (index + 1) % examples.count
                focus = .prompt
            } label: {
                Text(index + 1 == examples.count ? "Start again" : "Next example")
                    .foregroundStyle(Color(uiColor: .systemBackground))
                    .fixedSize(horizontal: false, vertical: true)
            }
            .buttonStyle(.borderedProminent)
            .tint(Color(uiColor: .label))
            .controlSize(.large)
        }
    }
}
