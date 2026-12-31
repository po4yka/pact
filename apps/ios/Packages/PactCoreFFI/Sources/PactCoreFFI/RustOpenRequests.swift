// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import Foundation
    internal import PactTrialBindings

    extension RustTrialEngine {
        func previewAction(_ draft: ActionDraft) async throws(TrialFailure) -> ApprovalTerms {
            try await run { exchange in
                switch draft {
                case .family(let action):
                    return .family(FamilyAction(try trialActionPreview(action: action.binding)))
                case .device(let change, let id):
                    let target = try exchange.deviceTarget(relationshipId: id)
                    return .device(change, DeviceTarget(target))
                case .details, .opinion:
                    return ApprovalTerms(
                        try trialTermsPreview(terms: TrialReviewTerms(open: draft))
                    )
                }
            }
        }

        func requestTerms(_ draft: ActionDraft, deferred: Bool)
            async throws(TrialFailure) -> Data
        {
            try await run { exchange in
                try exchange.requestTerms(
                    terms: TrialReviewTerms(open: draft),
                    deferred: deferred
                )
            }
        }
    }

    extension TrialReviewTerms {
        /// The terms of a new request type. The other drafts have their own calls.
        init(open draft: ActionDraft) throws {
            switch draft {
            case .details(.phoneNumber(let number)):
                self = .detailsConfirmation(detail: .phoneNumber(number: number))
            case .details(.bankAccount(let account)):
                self = .detailsConfirmation(detail: .bankAccount(account: account))
            case .opinion(let payment, let requester):
                self = .paymentOpinion(
                    opinion: TrialPaymentOpinion(
                        payment: TrialPayment(payment),
                        claimedRequester: requester
                    )
                )
            case .family, .device: throw TrialError.Rejected
            }
        }
    }

    extension SavedContact {
        init(_ value: TrialContact, exchange: TrialExchange) throws {
            self.init(value)
            let access = try exchange.requestAccess(relationshipId: value.relationshipId)
            requestKinds = Set(access.kinds.map(ApprovalIntent.init))
            opensAt = access.opensMillis.map(Date.milliseconds)
        }
    }
#endif
