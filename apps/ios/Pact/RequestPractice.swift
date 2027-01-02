// SPDX-License-Identifier: MPL-2.0

import PactDesign
import PactRequests
import SwiftUI

enum PracticeAnchor { case start, feedback }

struct PracticePage<Content: View>: View {
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @State private var visibleRows: [Int] = []
    @State private var readingRow: Int?
    @State private var viewport = CGSize.zero
    let answered: Bool
    @ViewBuilder let content: () -> Content

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                VStack(alignment: .leading, spacing: 12, content: content)
                    .frame(maxWidth: 640)
                    .padding(16)
                    .frame(maxWidth: .infinity)
                    .id(PracticeAnchor.start)
            }
            .onScrollTargetVisibilityChange(idType: Int.self, threshold: 0.75) { rows in
                visibleRows = rows
            }
            .onScrollPhaseChange { _, phase, context in
                if phase == .idle {
                    let scrolled = context.geometry.visibleRect.minY > 0
                    Task {
                        await Task.yield()
                        readingRow = scrolled ? visibleRows.min() : nil
                    }
                }
            }
            .onGeometryChange(for: CGSize.self) {
                $0.size
            } action: { size in
                viewport = size
            }
            .task(id: viewport) {
                guard !voiceOver, let readingRow else { return }
                try? await Task.sleep(for: .milliseconds(300))
                guard !Task.isCancelled, self.readingRow == readingRow else { return }
                reader.scrollTo(readingRow, anchor: .top)
            }
            .onChange(of: answered) {
                readingRow = nil
                guard !voiceOver else { return }
                if answered {
                    reader.scrollTo(PracticeAnchor.feedback)
                } else {
                    reader.scrollTo(PracticeAnchor.start, anchor: .top)
                }
            }
        }
        .readingPane()
        .keepsNavigationActionsVisible()
        .background(Color(uiColor: .systemGroupedBackground))
        .buttonStyle(.plain)
    }
}

struct PracticeGroup<Content: View>: View {
    var spacing: CGFloat = 12
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: spacing, content: content)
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
/// view (DESIGN.md §2.1). The grade and the answer appear in one frame.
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
            "The signatures show which device keys signed the reply. The device declined the request."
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
    var finish: (() -> Void)?
    var openRequests: (() -> Void)?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var index = 0
    @State private var choice: ReplyLesson?
    @AccessibilityFocusState private var focus: Focus?
    private enum Focus { case prompt, feedback }
    private let examples = ReplyLesson.allCases
    private var current: ReplyLesson { examples[index] }

    var body: some View {
        NavigationStack {
            PracticePage(answered: choice != nil) {
                example
                if let choice {
                    feedback(choice)
                } else {
                    choices
                }
            }
            .navigationTitle("Sample reply")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if let finish {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(action: finish) {
                            Label("Finish practice", systemImage: "xmark")
                        }
                        .accessibilityIdentifier("practice.finish")
                    }
                }
            }
            .toolbar {
                if choice == nil || openRequests != nil {
                    ToolbarItem(placement: .primaryAction) { LocalPaymentPreview() }
                }
            }
        }
    }

    private var example: some View {
        PracticeGroup {
            PracticeHeader(
                title: "Read a reply",
                notice: "Practice only. This exercise sends no requests."
            )
            VStack(alignment: .leading, spacing: 8) {
                Text("Example \(index + 1) of \(examples.count)")
                    .font(.subheadline.monospacedDigit())
                    .countTransition(index, reduceMotion: reduceMotion)
                Text(current.example)
                    .font(.headline)
                    .fixedSize(horizontal: false, vertical: true)
                Text("What can you conclude?")
                    .font(.body)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
            .accessibilityFocused($focus, equals: .prompt)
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
                    guard choice == nil else { return }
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
                ReplyExplanation(text: current.explanation)
            }
            .accessibilityElement(children: .combine)
            .accessibilityFocused($focus, equals: .feedback)
            .id(PracticeAnchor.feedback)
            Button {
                self.choice = nil
                index = (index + 1) % examples.count
                focus = .prompt
            } label: {
                Text(index + 1 == examples.count ? "Start again" : "Next example")
                    .font(.title3.bold())
                    .fixedSize(horizontal: false, vertical: true)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            if let openRequests {
                Button("Open requests", action: openRequests)
            } else {
                LocalPaymentPreview(compact: false)
            }
        }
        .buttonStyle(.borderless)
        .tint(Color(uiColor: .label))
        .controlSize(.large)
    }
}

private struct ReplyExplanation: View {
    let text: LocalizedStringKey
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shown = false

    var body: some View {
        PracticeText(text)
            .padding(.leading, 12)
            .overlay(alignment: .leading) {
                Capsule()
                    .fill(.secondary)
                    .frame(width: 3)
                    .opacity(shown || reduceMotion ? 1 : 0)
                    .animation(
                        PactMotion.fastEffects.animation(reduceMotion: reduceMotion),
                        value: shown
                    )
                    .accessibilityHidden(true)
                    .allowsHitTesting(false)
            }
            .onAppear { shown = true }
    }
}
