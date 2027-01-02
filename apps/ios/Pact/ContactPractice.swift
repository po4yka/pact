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
    var openContacts: (() -> Void)?
    var next: (() -> Void)?
    @Environment(\.dynamicTypeSize) private var size
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var exercise = CodeExercise()
    /// The answer of the user: a row number, or `nil` for "All rows match".
    private enum Answer: Equatable { case pending, chosen(Int?) }
    @State private var answer = Answer.pending
    @State private var marks: Set<Int> = []
    @State private var pickingRow = false
    @AccessibilityFocusState private var resultFocused: Bool
    @AccessibilityFocusState private var focusedRow: Int?

    var body: some View {
        NavigationStack {
            PracticePage(answered: answer != .pending) {
                if answer == .pending {
                    instructions
                } else {
                    PracticeText("Practice only. No devices are linked.")
                        .font(.subheadline)
                }
                codeRows
                if case .chosen(let chosen) = answer {
                    result(chosen)
                }
            }
            .navigationTitle("Sample codes")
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
        }
    }

    private func result(_ chosen: Int?) -> some View {
        PracticeGroup {
            feedback(chosen)
            Button {
                marks.removeAll()
                exercise = CodeExercise()
                answer = .pending
                focusedRow = 1
            } label: {
                Text("New codes")
                    .font(.title3.bold())
                    .fixedSize(horizontal: false, vertical: true)
            }
            .buttonStyle(.borderedProminent)
            .tint(Color(uiColor: .label))
            .foregroundStyle(Color(uiColor: .systemBackground))
            .controlSize(.large)
            if let openContacts {
                continuation("Open contacts", action: openContacts)
            } else if let next {
                continuation("Read a sample reply", action: next)
            }
        }
        .buttonStyle(.borderless)
        .tint(Color(uiColor: .label))
        .controlSize(.large)
        .id(PracticeAnchor.feedback)
    }

    private func continuation(_ title: LocalizedStringKey, action: @escaping () -> Void)
        -> some View
    {
        Button(action: action) {
            Label(title, systemImage: "arrow.forward")
                .fixedSize(horizontal: false, vertical: true)
                .frame(minHeight: 44)
        }
    }

    private var instructions: some View {
        PracticeGroup {
            if size.isAccessibilitySize {
                PracticeText("Compare each pair. No devices are linked.")
                    .font(.subheadline)
            } else {
                PracticeHeader(
                    title: "Compare two codes",
                    notice: "Practice only. No devices are linked."
                )
                Text("Compare each pair. Marks help you keep your place only.")
                    .font(.headline)
                    .lineSpacing(3)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    @ViewBuilder private var codeRows: some View {
        PracticeGroup(spacing: 4) {
            VStack(spacing: 4) {
                ForEach(1...exercise.rows.count, id: \.self) { number in
                    VStack(spacing: 4) {
                        comparison(number, row: exercise.rows[number - 1])
                        if number < exercise.rows.count { Divider() }
                    }
                    .id(number)
                }
            }
            .scrollTargetLayout()
        }
        if answer == .pending {
            if size.isAccessibilitySize {
                PracticeText("Marks help you keep your place only.")
                    .font(.subheadline)
            }
            Text("Rows marked: \(marks.count) of \(exercise.rows.count)")
                .font(.subheadline)
                .accessibilityIdentifier("practice.marked")
            PracticeGroup(spacing: 4) {
                Button {
                    choose(nil)
                } label: {
                    decisionLabel("All rows match")
                }
                Divider()
                Button {
                    pickingRow = true
                } label: {
                    decisionLabel("The codes are different")
                }
                .confirmationDialog(
                    "Which row differs?",
                    isPresented: $pickingRow,
                    titleVisibility: .visible
                ) {
                    ForEach(1...exercise.rows.count, id: \.self) { number in
                        Button("Row \(number)") { choose(number) }
                            .accessibilityIdentifier("practice.difference.\(number)")
                    }
                }
            }
        }
    }

    private func decisionLabel(_ title: LocalizedStringKey) -> some View {
        Text(title)
            .font(.body)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .contentShape(Rectangle())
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
                    if marks.contains(number) { marks.remove(number) } else { marks.insert(number) }
                } label: {
                    comparisonContent(number, row: row)
                }
                .foregroundStyle(.primary)
                .accessibilityAddTraits(marks.contains(number) ? .isSelected : [])
                .accessibilityIdentifier("practice.row.\(number)")
                .accessibilityLabel(Text("Row \(number)"))
                .accessibilityValue(Text(verbatim: row.reading))
                .accessibilityFocused($focusedRow, equals: number)
            } else {
                let label = String(localized: "Row \(number)", locale: .current.latinDigits)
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
            HStack {
                Text("Row \(number)")
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 4)
                if vertical { mark(number) }
            }
            .font(.body)
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
            if vertical {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 16) { codes(row) }.fixedSize()
                    VStack(alignment: .leading, spacing: 8) { codes(row) }
                }
            } else {
                codes(row)
            }
            if !vertical { mark(number) }
        }
        .font(.body)
        .padding(.vertical, 4)
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .contentShape(Rectangle())
    }

    @ViewBuilder private func codes(_ row: CodeExercise.Row) -> some View {
        Text(verbatim: row.first).monospaced()
        Text(verbatim: row.second).monospaced()
    }

    private func mark(_ number: Int) -> some View {
        Image(systemName: marks.contains(number) ? "checkmark.circle.fill" : "circle")
            .opacity(answer == .pending ? 1 : 0)
            .accessibilityHidden(true)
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
            } else {
                PracticeText(
                    "All rows match. A real check also requires you to confirm who is with you."
                )
            }
            PracticeText(
                "In person, each phone shows one column. Compare rows with the same number. Stop if any character differs."
            )
        }
        .accessibilityElement(children: .combine)
        .accessibilityFocused($resultFocused)
    }
}
