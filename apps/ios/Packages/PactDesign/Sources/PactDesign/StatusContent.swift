// SPDX-License-Identifier: MPL-2.0

public import Foundation

/// The content of one status view: a role, a symbol, a short label, and an
/// optional detail line (docs/DESIGN.md §3.1).
///
/// This is a design-level value. It does not map a trust state or an
/// operation state of the Rust core: the caller selects the role, the symbol,
/// and the text. A fact that Pact did not verify does not use the `verified`
/// role (docs/DESIGN.md §4).
public nonisolated struct StatusContent: Sendable, Equatable {
    /// The color role of the status.
    public let role: StatusRole
    /// The name of an SF Symbol. The symbol is never the only signal: the
    /// view also shows the label (docs/DESIGN.md §2.3).
    public let symbolName: String
    /// The short label, for example "Verified in person".
    public let label: LocalizedStringResource
    /// An optional line that gives more detail about the status.
    public let detail: LocalizedStringResource?

    /// Creates the content of a status view.
    public nonisolated init(
        role: StatusRole,
        symbolName: String,
        label: LocalizedStringResource,
        detail: LocalizedStringResource? = nil
    ) {
        self.role = role
        self.symbolName = symbolName
        self.label = label
        self.detail = detail
    }
}
