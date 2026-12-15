// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI

struct PracticeHeader: View {
    let title: LocalizedStringKey
    let notice: LocalizedStringKey

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                SplitDisc(stage: 0).frame(width: 52, height: 52)
                VStack(alignment: .leading) {
                    Text("Practice").font(.subheadline)
                    Text(title).font(.title2.bold()).accessibilityAddTraits(.isHeader)
                }
            }
            Text(notice).font(.callout)
        }
        .padding(.vertical, 6)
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
            List {
                Section {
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
        Section {
            ForEach(
                [ReplyLesson.approve, .decline, .invalid, .expired, .unknown],
                id: \.self
            ) { answer in
                Button {
                    choice = answer
                    focus = .feedback
                } label: {
                    Text(answer.answer)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(minHeight: 44)
                }
            }
        }
    }

    private func feedback(_ choice: ReplyLesson) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 8) {
                Text(choice == current ? "Correct" : "Check the explanation").font(.subheadline)
                Text(current.answer).font(.headline)
                Text(current.explanation)
            }
            .accessibilityElement(children: .combine)
            .accessibilityFocused($focus, equals: .feedback)
            Button(index + 1 == examples.count ? "Start again" : "Next example") {
                self.choice = nil
                index = (index + 1) % examples.count
                focus = .prompt
            }
            .frame(minHeight: 44)
        }
    }
}
