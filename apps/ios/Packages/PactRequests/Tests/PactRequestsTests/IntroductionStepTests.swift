// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactDesign
    import Testing

    @testable import PactRequests

    @Suite struct IntroductionStepTests {
        @Test func confirmationNamesTheActionBeforeEachTransfer() {
            let steps: [IntroductionStep] = [
                .consentRequest, .consent, .disclosure, .offer, .forwardedOffer, .challenge,
                .proof, .acknowledgement,
            ]
            let actions = steps.compactMap(\.confirmation)
            #expect(actions.count == steps.count)
            #expect(actions.first == requestsText("Allow card sharing"))
            #expect(actions.last == requestsText("Add this device"))
            #expect(IntroductionStep.complete.confirmation == nil)
        }

        @Test func consentPrecedesDisclosureAndTheDirectExchangeBypassesThePrimary() {
            #expect(
                IntroductionStep(rawValue: 1)?.question
                    == requestsText(
                        "Allow the primary phone to share your device card with this linked phone? The card includes your name, device ID and public keys."
                    )
            )
            #expect(
                IntroductionStep(rawValue: 2)?.question
                    == requestsText(
                        "The contact agreed. Share only this contact’s card with your linked phone?"
                    )
            )
            #expect(
                IntroductionStep(rawValue: 3)?.question
                    == requestsText(
                        "Accept the contact introduced by your primary phone and start a direct key check? You have not met in person through this process."
                    )
            )
            #expect(
                IntroductionStep(rawValue: 4)?.question
                    == requestsText("Send your linked phone’s signed offer to this contact?")
            )
            #expect(
                IntroductionStep(rawValue: 5)?.question
                    == requestsText(
                        "Start a direct key check with this linked phone? The primary phone cannot answer for it."
                    )
            )
            #expect(
                IntroductionStep(rawValue: 6)?.question
                    == requestsText(
                        "Answer this contact’s key check and ask them to confirm their key?"
                    )
            )
            #expect(
                IntroductionStep(rawValue: 7)?.question
                    == requestsText(
                        "Add this device after direct key confirmation? This introduction does not include an in-person comparison."
                    )
            )
            #expect(
                IntroductionStep(rawValue: 8)?.question
                    == requestsText(
                        "Add this device after direct key confirmation? This introduction does not include an in-person comparison."
                    )
            )
        }

        @Test func onlyTheEndpointsExchangeTheLastThreeFiles() {
            let messages = (1...8).compactMap { IntroductionStep(rawValue: $0)?.destination }
            #expect(
                messages == [
                    requestsText("Send this file to the contact shown below."),
                    requestsText("Send this file to the primary phone."),
                    requestsText("Send this file to the linked phone."),
                    requestsText("Send this file to the primary phone."),
                    requestsText("Send this file to the contact shown below."),
                    requestsText("Send this file to the linked phone."),
                    requestsText("Send this file to the contact shown below."),
                    requestsText(
                        "Contact added. Send this last file to the linked phone to finish its check."
                    ),
                ]
            )
        }

        @Test(arguments: [-1, 0, 9, Int.max])
        func noDeliveryOrConsentForTerminalOrInvalidSteps(_ step: Int) {
            #expect(IntroductionStep(rawValue: step)?.question == nil)
            #expect(IntroductionStep(rawValue: step)?.destination == nil)
        }

        @Test func introducedContactNeedsAttentionEvenOnApproval() {
            let fact = ResultFact(subject: .contactLink(.introduced), status: .needsAttention)
            let outcome = ApprovalOutcome(facts: [fact], headline: 0, decision: .approve)
            #expect(ResultPresentation.feedback(for: outcome) == .warning)
            #expect(
                ResultPresentation.content(of: fact, locale: Locale(identifier: "en")).label
                    == requestsText(
                        "A linked phone introduced this contact. The keys were not compared in person."
                    )
            )
        }

        @Test func previewResumeAndCancellationNeverAskForSignature() {
            let id = Data(repeating: 1, count: 32)
            #expect(!PortableAction.currentIntroduction.signs)
            #expect(!PortableAction.cancelIntroduction.signs)
            #expect(!PortableAction.previewIntroduction(id, Data()).signs)
            #expect(PortableAction.advanceIntroduction(id, Data()).signs)
            #expect(PortableAction.introduceContact(id, Data()).signs)
        }
    }
#endif
