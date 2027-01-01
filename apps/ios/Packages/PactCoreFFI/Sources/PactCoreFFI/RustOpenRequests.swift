// SPDX-License-Identifier: MPL-2.0

#if DEBUG && canImport(PactTrialRustFFI)
    internal import PactTrialBindings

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

    extension ApprovalIntent {
        init(_ intent: TrialIntentKind) {
            switch intent {
            case .contactCheck: self = .contactCheck
            case .claimConfirmation: self = .claimConfirmation
            case .detailsConfirmation: self = .detailsConfirmation
            case .paymentOpinion: self = .paymentOpinion
            case .actionApproval: self = .actionApproval
            case .deviceAdmission: self = .deviceAdmission
            case .deviceRevocation: self = .deviceRevocation
            }
        }
    }
#endif
