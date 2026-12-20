// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import Testing

struct LocalPreviewTests {
    @Test func thePreviewUsesExactTermsAndRejectsRounding() async throws {
        var draft = PaymentDraft()
        draft.amount = "25.50"
        draft.currency = "GEL"
        draft.account = "ABCD1234"
        draft.beneficiary = "Example"
        draft.purpose = "Rent"
        #expect(try await draft.invalidField() == nil)
        let terms = try await draft.localPreview()
        #expect(terms.account == "ABCD 1234")
        #expect(terms.amount == "25.50\u{a0}GEL")
        draft.amount = "25.501"
        #expect(try await draft.invalidField() == .amount)
        await #expect(throws: PactCoreError.self) { try await draft.localPreview() }
    }
}
