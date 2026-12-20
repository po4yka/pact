// SPDX-License-Identifier: MPL-2.0

import PactDesign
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

    #if DEBUG
        /// `-PactUITestPracticeDifference <row>`: the row that differs in each exercise of a
        /// debug build, so that a UI test always audits the highlighted row.
        static let differenceArgument = "-PactUITestPracticeDifference"
    #endif

    /// A random row that differs, or no row. A debug build takes the row from
    /// ``differenceArgument`` when the launch arguments contain it.
    static func randomDifference(
        arguments: [String] = ProcessInfo.processInfo.arguments
    ) -> Int? {
        #if DEBUG
            if let key = arguments.firstIndex(of: differenceArgument),
                let row = arguments.dropFirst(key + 1).first.flatMap({ Int($0) }),
                (1...4).contains(row)
            {
                return row
            }
        #endif
        return Bool.random() ? Int.random(in: 1...4) : nil
    }

    init(difference: Int? = randomDifference()) {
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
    var finish: (() -> Void)?
    @Environment(\.dynamicTypeSize) private var size
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var exercise = CodeExercise()
    /// The answer of the user: a row number, or `nil` for "All rows match".
    private enum Answer: Equatable { case pending, chosen(Int?) }
    @State private var answer = Answer.pending
    @AccessibilityFocusState private var resultFocused: Bool
    @AccessibilityFocusState private var startFocused: Bool

    var body: some View {
        NavigationStack {
            PracticePage(answered: answer != .pending) {
                PracticeGroup {
                    PracticeHeader(
                        title: "Compare two codes",
                        notice: "Practice only. These codes do not link devices or save contacts."
                    )
                    Text(
                        "Compare each pair. Select the row that differs or confirm that all rows match."
                    )
                    .font(.headline)
                    .lineSpacing(3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityFocused($startFocused)
                }
                codeRows
                if case .chosen(let chosen) = answer {
                    PracticeGroup {
                        feedback(chosen)
                        Button {
                            exercise = CodeExercise()
                            answer = .pending
                            startFocused = true
                        } label: {
                            Text("New codes")
                                .font(.title3.bold())
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .buttonStyle(.borderedProminent)
                        .controlSize(.large)
                    }
                    .id(PracticeAnchor.feedback)
                }
            }
            .navigationTitle("Contacts")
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
        }
    }

    private var codeRows: some View {
        PracticeGroup(spacing: 4) {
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
        guard answer == .pending else { return }
        answer = .chosen(index)
        resultFocused = true
    }

    /// A code row is a button until the user answers. After the answer, it only shows the codes,
    /// at full contrast. Invert the system colors on the row that differs.
    /// Only the edges move so that the text has full contrast from the first frame.
    private func comparison(_ number: Int, row: CodeExercise.Row) -> some View {
        let highlight = answer != .pending && exercise.difference == number
        return ZStack(alignment: .leading) {
            if answer == .pending {
                Button {
                    choose(number)
                } label: {
                    comparisonContent(number, row: row)
                }
                .foregroundStyle(.primary)
                .accessibilityLabel(Text("Row \(number)"))
                .accessibilityValue(Text(verbatim: row.reading))
            } else {
                let label = String(localized: "Row \(number)")
                comparisonContent(number, row: row)
                    .foregroundStyle(Color(uiColor: highlight ? .systemBackground : .label))
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(Text(verbatim: label + ", " + row.reading))
                    .accessibilityAddTraits(.isStaticText)
            }
        }
        .background {
            RoundedRectangle(cornerRadius: 10)
                .fill(Color(uiColor: .label))
                .padding(.horizontal, highlight ? -8 : -4)
                .animation(
                    highlight ? PactMotion.fastEffects.animation(reduceMotion: reduceMotion) : nil,
                    value: highlight
                )
                .opacity(highlight ? 1 : 0)
                .accessibilityHidden(true)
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
