// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.designsystem

/** How a [TermsRow] shows its value. */
public enum class TermsValueStyle {
    /** Text, for example a payee or a purpose. */
    Text,

    /** The full name of the recipient. */
    Payee,

    /** Tabular figures, for an account number, a code, or a date (docs/DESIGN.md §2.2). */
    TabularFigures,

    /** A full device fingerprint in groups of four characters ([FingerprintText]). */
    Fingerprint,

    /**
     * An amount with its currency: the `headlineSmall` type role with tabular figures
     * (docs/DESIGN.md §2.2, §9.3).
     */
    Amount,
}
