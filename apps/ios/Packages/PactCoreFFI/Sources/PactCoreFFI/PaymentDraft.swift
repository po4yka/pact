// SPDX-License-Identifier: MPL-2.0

/// A field that fails the local Rust payment check.
public enum PaymentField: Sendable, Hashable {
    case amount, currency, beneficiary, account, purpose
}

/// The user's exact input. Only Rust converts an amount to minor units.
public struct PaymentDraft: Equatable, Sendable {
    /// The amount in major units with no grouping.
    public var amount = ""
    /// The ISO 4217 code.
    public var currency = ""
    /// The name of the payee.
    public var beneficiary = ""
    /// The account before formatting.
    public var account = ""
    /// The reason for the payment.
    public var purpose = ""

    /// Creates an empty form.
    public init() {}
}
