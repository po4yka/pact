// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    @Suite struct RestoredReviewTests {
        @Test func aReviewOfAStoredKeyIsReadAgainWhenTheUserOpensIt() async {
            func saved(_ problem: BiometricKeyProblem) -> ResumedContact {
                var review = makeReview()
                review.biometricKey = .unusable(problem)
                return ResumedContact(
                    contact: savedContact(1),
                    pending: false,
                    outgoing: nil,
                    review: review,
                    reply: nil
                )
            }
            let journal = FakeJournalSession()
            let selection = saved(.off)
            journal.state.withLock { $0.selected = selection }
            let model = InboxModel(session: journal)
            model.restore(selection, records: [])
            await model.openIncoming()

            let next = saved(.replaced)
            journal.state.withLock { $0.selected = next }
            model.back()
            await model.openIncoming()
            #expect(model.flow?.review.biometricKey == .unusable(.replaced))
        }

        @Test(arguments: [true, false])
        func aRestoredRequestOpensAgainAfterAFailedDecision(stillOpen: Bool) async {
            func saved(_ review: ApprovalReview?) -> ResumedContact {
                ResumedContact(
                    contact: savedContact(1),
                    pending: false,
                    outgoing: nil,
                    review: review,
                    reply: nil
                )
            }
            let journal = FakeJournalSession()
            let selection = saved(makeReview())
            journal.state.withLock { $0.selected = selection }
            let model = InboxModel(session: journal)
            model.restore(selection, records: [])
            await model.openIncoming()
            await model.flow?.decline()
            #expect(model.flow?.state == .failed(.unavailable))
            #expect(model.reviewable)

            let next = saved(stillOpen ? makeReview() : nil)
            journal.state.withLock { $0.selected = next }
            await model.reviewAgain()
            #expect(journal.state.withLock { $0.actions.count } == 1)
            #expect(model.route == (stillOpen ? .review : .inbox))
            #expect(model.flow?.state == (stillOpen ? .reviewing : nil))
            #expect(model.message == (stillOpen ? nil : .expired))
            #expect(model.reviewable == stillOpen)
        }
    }
#endif
