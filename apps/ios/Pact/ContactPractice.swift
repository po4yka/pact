// SPDX-License-Identifier: MPL-2.0

import SwiftUI

/// Local reading exercise. These short codes never enter a pairing session.
struct CodeExercise {
    let rows: [Row]
    let difference: Int?

    struct Row {
        let first: String
        let second: String

        var reading: String {
            [first, second].map { $0.map(String.init).joined(separator: " ") }.joined(
                separator: ", "
            )
        }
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
    @Environment(\.dynamicTypeSize) private var size
    @State private var exercise = CodeExercise()
    /// The answer of the user: a row number, or `nil` for "All rows match".
    private enum Answer: Equatable { case pending, chosen(Int?) }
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
                        .font(.headline)
                        .lineSpacing(3)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityFocused($startFocused)
                    }
                }
                if case .chosen(let chosen) = answer {
                    PracticeGroup {
                        feedback(chosen)
                        Button {
                            exercise = CodeExercise()
                            answer = .pending
                            startFocused = true
                        } label: {
                            Text("New codes")
                                .foregroundStyle(Color(uiColor: .systemBackground))
                                .fixedSize(horizontal: false, vertical: true)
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
                        .font(.body)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .contentShape(Rectangle())
                }
            }
        }
    }

    private func choose(_ index: Int?) {
        answer = .chosen(index)
        resultFocused = true
    }

    /// A code row is a button until the user answers. After the answer, it only shows the codes,
    /// at full contrast, and the row that differs has a neutral background.
    @ViewBuilder
    private func comparison(_ number: Int, row: CodeExercise.Row) -> some View {
        if answer == .pending {
            Button {
                choose(number)
            } label: {
                comparisonContent(number, row: row)
            }
            .accessibilityLabel(Text("Row \(number)"))
            .accessibilityValue(Text(verbatim: row.reading))
            .foregroundStyle(.primary)
        } else {
            comparisonContent(number, row: row)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(Text("Row \(number)"))
                .accessibilityValue(Text(verbatim: row.reading))
                .background(
                    exercise.difference == number
                        ? Color.primary.opacity(0.10)
                        : Color(uiColor: .secondarySystemGroupedBackground)
                )
        }
    }

    private func comparisonContent(_ number: Int, row: CodeExercise.Row) -> some View {
        let vertical = size >= .xxLarge
        let layout =
            vertical
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout(spacing: 14))
        return layout {
            Text("Row \(number)")
                .font(.body)
                .frame(maxWidth: .infinity, alignment: .leading)
                .fixedSize(horizontal: false, vertical: true)
            Text(verbatim: row.first).monospaced()
            Text(verbatim: row.second).monospaced()
        }
        .font(.body)
        .padding(.vertical, 4)
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .contentShape(Rectangle())
    }

    private func label(_ answer: Int?) -> Text {
        if let answer { Text("Row \(answer)") } else { Text("All rows match") }
    }

    private func feedback(_ chosen: Int?) -> some View {
        PracticeFeedback(
            chosen: label(chosen),
            correctAnswer: label(exercise.difference),
            correct: chosen == exercise.difference
        ) {
            if let number = exercise.difference {
                PracticeText("The codes differ in row \(number). Stop the comparison.")
                PracticeText(
                    "When you meet, compare the full codes on both phones. If any character differs, stop."
                )
            } else {
                PracticeText(
                    "All rows match. A real check also requires you to confirm who is with you."
                )
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityFocused($resultFocused)
    }
}
