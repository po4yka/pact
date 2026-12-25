// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI
import Testing

@testable import PactRequests

/// Snapshot tests of the layout of the payment form.
@MainActor
@Suite struct PaymentFormTests {
    private func editor(amount: String = "500.00", currency: String = "GEL") -> PaymentEditor {
        let editor = PaymentEditor()
        editor.draft.amount = amount
        editor.draft.currency = currency
        editor.draft.beneficiary = "Nino Beridze"
        editor.draft.account = "GE29NB0000000101904917"
        editor.draft.purpose = "Rent for December"
        return editor
    }

    /// The privacy cover hides a screen that is not in an active scene.
    private func form(_ editor: PaymentEditor) -> some View {
        NavigationStack { PaymentForm(editor: editor) {}.content }
            .environment(\.scenePhase, .active)
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func theFilledForm(variant: SnapshotVariant) {
        assertScreen(form(editor()), variant, named: "payment-form")
    }

    @Test(arguments: [SnapshotVariant.light, .largeText])
    func aLongAmountMovesTheCurrencyAndStaysComplete(variant: SnapshotVariant) {
        let screen = form(editor(amount: "184467440737095516.15"))
        assertScreen(screen, variant, named: "payment-long-amount")
    }

    @Test func theRightToLeftFormShowsAWideCurrency() {
        let screen = form(editor(currency: "MWK")).environment(\.layoutDirection, .rightToLeft)
        assertScreen(screen, .light, named: "payment-rtl")
    }

    @Test(arguments: [SnapshotVariant.light, .largeText])
    func anErrorIsBelowItsField(variant: SnapshotVariant) {
        for field in [PaymentField.amount, .currency, .account] {
            let editor = editor(currency: "gel")
            editor.invalidField = field
            assertScreen(form(editor), variant, named: "payment-error-\(field)")
        }
    }
}
