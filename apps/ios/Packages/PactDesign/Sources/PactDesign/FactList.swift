// SPDX-License-Identifier: MPL-2.0

public import SwiftUI

/// A `Section` with one status view for each fact of a result
/// (docs/DESIGN.md §4, §9.4).
///
/// The view shows the facts in the given order and does not sort them. The
/// caller gives them in the order of docs/ARCHITECTURE.md §16.5. Each fact
/// stays a separate row: the list does not reduce the facts to one mark
/// (docs/DESIGN.md §1, item 3).
///
/// Put the view in a `List` or a `Form`.
public struct FactList: View {
    private let title: LocalizedStringResource?
    private let facts: [StatusContent]

    /// Creates a section that shows `facts` in their order, with an optional
    /// section title.
    public init(_ title: LocalizedStringResource? = nil, facts: [StatusContent]) {
        self.title = title
        self.facts = facts
    }

    /// The section with one status view for each fact.
    public var body: some View {
        Section {
            // The facts are an immutable list whose order is its meaning, so
            // the position identifies a row. A status view has no state that
            // a change of identity could lose.
            ForEach(facts.indices, id: \.self) { index in
                StatusView(facts[index])
            }
        } header: {
            if let title {
                Text(title)
            }
        }
    }
}

#if DEBUG
    #Preview("Facts of a result") {
        List {
            FactList("Result", facts: sampleResultFacts)
        }
    }
#endif
