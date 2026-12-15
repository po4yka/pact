// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// Local reading exercise. These short codes never enter a pairing session.
struct CodeExercise {
    let rows: [Row]
    let difference: Int?

    struct Row {
        let first: String
        let second: String
    }

    private static func digits(_ value: UInt16) -> String {
        let text = String(value, radix: 16, uppercase: true)
        return String(repeating: "0", count: 4 - text.count) + text
    }

    init(difference: Int? = Bool.random() ? Int.random(in: 1...4) : nil) {
        self.difference = difference
        rows = (1...4).map { number in
            let value = UInt16.random(in: .min ... .max)
            let changed = value ^ (1 << (4 * Int.random(in: 0...3)))
            return Row(
                first: Self.digits(value),
                second: Self.digits(number == difference ? changed : value)
            )
        }
    }
}

struct ContactPractice: View {
    @State private var exercise = CodeExercise()
    private enum Answer { case pending, correct, incorrect }
    @State private var answer = Answer.pending
    @AccessibilityFocusState private var resultFocused: Bool
    @AccessibilityFocusState private var startFocused: Bool

    var body: some View {
        NavigationStack {
            PracticePage {
                PracticeGroup {
                    PracticeHeader(
                        title: "Compare two codes",
                        notice: "Practice only. These codes do not link devices or save contacts."
                    )
                    if answer == .pending {
                        Text(
                            "Compare each pair. Select the row that differs or confirm that all rows match."
                        )
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityFocused($startFocused)
                    }
                }
                if answer != .pending {
                    PracticeGroup {
                        feedback(answer == .correct)
                        Button("New codes") {
                            exercise = CodeExercise()
                            answer = .pending
                            startFocused = true
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(Color(uiColor: .label))
                        .controlSize(.large)
                    }
                }
                codeRows
            }
            .navigationTitle("Contacts")
        }
    }

    private var codeRows: some View {
        PracticeGroup {
            ForEach(Array(exercise.rows.enumerated()), id: \.offset) { index, row in
                if index > 0 { Divider() }
                comparison(index + 1, row: row)
            }
            if answer == .pending {
                Divider()
                Button {
                    choose(nil)
                } label: {
                    Text("All rows match")
                        .font(.headline)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .contentShape(Rectangle())
                }
            }
        }
    }

    private func choose(_ index: Int?) {
        answer = index == exercise.difference ? .correct : .incorrect
        resultFocused = true
    }

    private func comparison(_ number: Int, row: CodeExercise.Row) -> some View {
        Button {
            choose(number)
        } label: {
            ViewThatFits(in: .horizontal) {
                HStack {
                    Text("Row \(number)").fixedSize()
                    Spacer(minLength: 12)
                    digits(row)
                }
                VStack(alignment: .leading) {
                    Text("Row \(number)")
                    digits(row)
                }
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .foregroundStyle(.primary)
        .disabled(answer != .pending)
        .background(
            answer != .pending && exercise.difference == number
                ? Color.primary.opacity(0.10) : Color(uiColor: .secondarySystemGroupedBackground)
        )
    }

    private func digits(_ row: CodeExercise.Row) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 24) { pair(row) }.fixedSize()
            VStack(alignment: .leading) { pair(row) }
        }
        .font(.body.monospaced().weight(.medium))
        .environment(\.layoutDirection, .leftToRight)
    }

    @ViewBuilder
    private func pair(_ row: CodeExercise.Row) -> some View {
        Text(verbatim: row.first).speechSpellsOutCharacters()
        Text(verbatim: row.second).speechSpellsOutCharacters()
    }

    private func feedback(_ correct: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(correct ? "Correct" : "Check the explanation").font(.headline)
            if let number = exercise.difference {
                Text("Row \(number) differs. Stop the comparison.")
                Text(
                    "When you meet, compare the full codes on both phones. If any character differs, stop."
                )
            } else {
                Text("All rows match. A real check also requires you to confirm who is with you.")
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityFocused($resultFocused)
    }
}
