// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import Synchronization
    import Testing
    import UserNotifications

    @testable import PactRequests

    @Suite struct RequestNotificationTests {
        @Test func onlyTheFirstSuccessfulImportAnnouncesARequest() async {
            let session = FakeRequestSession()
            let model = InboxModel(session: session)
            var alerts = 0
            model.onNewRequest = { alerts += 1 }
            await model.refresh()
            await model.sendContactCheck()
            await model.verify(Data([1]))
            #expect(alerts == 0)
            model.back()
            await model.verify(Data([2]))
            #expect(alerts == 1)
            model.back()
            await model.openIncoming()
            await model.reviewAgain()
            #expect(alerts == 1)
            session.state.withLock { $0.reviewResult = .failure(RequestFailure(.outcomeUnknown)) }
            await model.verify(Data([3]))
            #expect(alerts == 1)
        }

        @Test func theSystemReceivesOnlyTheFixedBody() {
            let request = RequestNotifications.request()
            let content = request.content
            #expect(request.identifier == "PactNewRequest")
            #expect(request.trigger == nil)
            #expect(content.body == String(localized: requestsText("New Pact request")))
            #expect(content.title.isEmpty)
            #expect(content.subtitle.isEmpty)
            #expect(content.categoryIdentifier.isEmpty)
            #expect(content.threadIdentifier.isEmpty)
            #expect(content.userInfo.isEmpty)
            #expect(content.attachments.isEmpty)
            #expect(content.badge == nil)
        }
    }
#endif
