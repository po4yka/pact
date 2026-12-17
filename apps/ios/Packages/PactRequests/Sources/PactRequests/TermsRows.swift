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
    @Environment(\.locale) private var locale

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
        if case .claimConfirmation(let claim) = terms {
            Section {
                TermsRow(
                    requestsText("Amount"),
                    value: claim.amount,
                    style: .amount,
                    spokenValue: Self.spokenAmount(claim, locale: locale)
                )
                TermsRow(requestsText("Payee"), value: claim.payeeName, style: .payee)
                TermsRow(requestsText("Account"), value: claim.account, style: .tabularFigures)
                TermsRow(requestsText("Purpose"), value: claim.purpose)
            } header: {
                Text(requestsText("Terms"))
                    .foregroundStyle(Color(uiColor: .label))
            }
        }
    }
}

/// The line about two system prompts. It shows only when the core says 2.
struct PromptCountLine: View {
    let prompts: Int

    var body: some View {
        if prompts == 2 {
            Text(requestsText("Your device asks you to confirm 2 times."))
        }
    }
}
