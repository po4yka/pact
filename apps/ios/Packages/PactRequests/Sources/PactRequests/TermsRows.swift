// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import PactDesign
import SwiftUI

/// The "Terms" section of a claim. A contact check has no terms and no
/// section. Each value is the text that the Rust core gave (docs/DESIGN.md
/// §4).
struct TermsSection: View {
    let terms: ApprovalTerms
    var place: ReadingPlace?

    /// The amount as VoiceOver reads it: the text from Rust, with the ISO
    /// 4217 code at its end replaced by the name of the currency in the
    /// language of the app (docs/DESIGN.md §6.1, §7). The digits stay as Rust
    /// gives them.
    static func spokenAmount(_ claim: PaymentClaimText, locale: Locale) -> String {
        guard claim.amount.hasSuffix(claim.currencyCode),
            let name = locale.localizedString(forCurrencyCode: claim.currencyCode)
        else { return claim.amount }
        return String(claim.amount.dropLast(claim.currencyCode.count)) + name
    }

    var body: some View {
        if terms != .contactCheck {
            Section {
                if case .claimConfirmation(let claim) = terms {
                    PaymentTermsRows(claim: claim, place: place)
                }
                OpenTermsRows(terms: terms, place: place)
                #if DEBUG
                    ActionTermsRows(terms: terms, place: place)
                #endif
            } header: {
                Text(requestsText("Terms"))
                    .font(.headline)
                    .foregroundStyle(Color(uiColor: .label))
                    .accessibilityIdentifier("terms.title")
            }
        }
    }
}

/// Use the same fields and accessible amount in history and during review.
struct PaymentTermsRows: View {
    let claim: PaymentClaimText
    var place: ReadingPlace?
    @Environment(\.locale) private var locale

    var body: some View {
        TermsRow(
            requestsText("Amount"),
            value: claim.amount,
            style: .amount,
            spokenValue: TermsSection.spokenAmount(claim, locale: locale)
        )
        .readingRow(.term(0), in: place)
        TermsRow(requestsText("Payee"), value: claim.payeeName, style: .payee)
            .readingRow(.term(1), in: place)
        TermsRow(requestsText("Account"), value: claim.account, style: .tabularFigures)
            .readingRow(.term(2), in: place)
        TermsRow(requestsText("Purpose"), value: claim.purpose)
            .readingRow(.term(3), in: place)
    }
}

/// The line about two system prompts. It shows only when the core says 2.
struct PromptCountLine: View {
    let prompts: Int
    var place: ReadingPlace?

    var body: some View {
        if prompts == 2 {
            Text(requestsText("Your device asks you to confirm 2 times."))
                .readingRow(.prompts, in: place)
        }
    }
}
