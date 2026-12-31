// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
import SwiftUI

extension ContactDetailText {
    var label: LocalizedStringResource {
        switch self {
        case .phoneNumber: requestsText("Phone number")
        case .bankAccount: requestsText("Bank account")
        }
    }

    var question: LocalizedStringResource {
        switch self {
        case .phoneNumber: requestsText("Is this your phone number?")
        case .bankAccount: requestsText("Is this your bank account?")
        }
    }

    var approveLabel: LocalizedStringResource {
        switch self {
        case .phoneNumber: requestsText("Confirm that this is my number")
        case .bankAccount: requestsText("Confirm that this is my account")
        }
    }

    var confirmation: LocalizedStringResource {
        switch self {
        case .phoneNumber:
            requestsText("You confirm that this is your phone number. Pact changes no contact.")
        case .bankAccount:
            requestsText("You confirm that this is your bank account. Pact changes no contact.")
        }
    }
}

extension ApprovalTerms? {
    /// What an approval of new details shows. Without the terms, the text does
    /// not say which of the two it was.
    var detailsResult: LocalizedStringResource {
        guard case .detailsConfirmation(let detail) = self else {
            return requestsText(
                "The device confirmed the number or account. Pact did not change the contact."
            )
        }
        switch detail {
        case .phoneNumber:
            return requestsText(
                "The device confirmed this phone number. Pact did not change the contact."
            )
        case .bankAccount:
            return requestsText(
                "The device confirmed this bank account. Pact did not change the contact."
            )
        }
    }
}

/// The date and time when more request types open, in the form of the other journal dates.
nonisolated func openingTime(_ date: Date) -> String {
    date.formatted(
        Date.FormatStyle(
            date: .abbreviated,
            time: .shortened,
            locale: .current.latinDigits,
            calendar: Calendar(identifier: .gregorian)
        )
    )
}

/// When more request types open for a remote contact (ADR-053, wait rule 5).
struct OpensAtNote: View {
    let opens: Date

    var body: some View {
        Text(
            requestsText(
                "Payment, number and account requests open on \(openingTime(opens)). A meeting in person opens them now."
            )
        )
        .accessibilityIdentifier("requests.opens")
    }
}

/// The rows of new details and of a payment that needs an opinion. Other terms
/// have rows of their own.
struct OpenTermsRows: View {
    let terms: ApprovalTerms
    var place: ReadingPlace?

    var body: some View {
        switch terms {
        case .detailsConfirmation(let detail):
            TermsRow(detail.label, value: detail.value, style: .tabularFigures)
                .readingRow(.term(0), in: place)
        case .paymentOpinion(let opinion):
            PaymentTermsRows(claim: opinion.payment, place: place)
            TermsRow(requestsText("Who asks for the money"), value: opinion.claimedRequester)
                .readingRow(.term(4), in: place)
        case .contactCheck, .claimConfirmation:
            EmptyView()
        #if DEBUG
            case .family, .device:
                EmptyView()
        #endif
        }
    }
}

extension PaymentForm {
    /// The invalid payment field of the draft, or else its checked terms.
    func check(_ input: PaymentDraft, requester: String) async -> (PaymentField?, ReviewedPayment?)
    {
        var diagnosed = true
        var field: PaymentField?
        do { field = try await input.invalidField() } catch { diagnosed = false }
        guard !Task.isCancelled, editor.checkingPreview, field == nil, diagnosed || !editor.opinion
        else { return (field, nil) }
        return (nil, await preview(input, requester: requester))
    }

    /// The checked terms of the draft, for a payment request or for a request for an opinion.
    /// The caller checks the payment fields first, so a refused opinion marks the requester.
    func preview(_ input: PaymentDraft, requester: String) async -> ReviewedPayment? {
        #if DEBUG
            if editor.opinion {
                guard let directory, let model,
                    case .paymentOpinion(let text) = await directory.previewAction(
                        .opinion(input, claimedRequester: requester),
                        in: model
                    )
                else {
                    if directory?.failure == nil {
                        editor.requesterInvalid = true
                        editor.requesterRefusals += 1
                    }
                    return nil
                }
                return ReviewedPayment(
                    input: input,
                    terms: text.payment,
                    requester: text.claimedRequester
                )
            }
        #endif
        let terms: PaymentClaimText?
        if let session {
            terms = try? await session.preview(input)
        } else {
            terms = try? await input.localPreview()
        }
        return terms.map { ReviewedPayment(input: input, terms: $0) }
    }
}
