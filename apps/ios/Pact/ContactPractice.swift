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
                        .font(.headline)
                        .lineSpacing(3)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityFocused($startFocused)
                    }
                }
                if answer != .pending {
                    PracticeGroup {
                        feedback(answer == .correct)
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
            let vertical = size >= .xxLarge
            let layout =
                vertical
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
                : AnyLayout(HStackLayout(spacing: 14))
            layout {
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
        .accessibilityLabel(Text("Row \(number)"))
        .accessibilityValue(Text(verbatim: row.reading))
        .foregroundStyle(.primary)
        .disabled(answer != .pending)
        .background(
            answer != .pending && exercise.difference == number
                ? Color.primary.opacity(0.10) : Color(uiColor: .secondarySystemGroupedBackground)
        )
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
