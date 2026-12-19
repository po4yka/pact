// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CloudKit
    import Foundation
    import Testing

    @testable import PactRequests

    @Suite struct CloudAlertsTests {
        @Test func publicFieldsAndAlertAreIndependentOfContactsAndTerms() throws {
            let tag = String(repeating: "a", count: 64)
            let item = CloudAlerts.trigger(tag: tag, name: "record")
            #expect(item.recordType == "PactAlert")
            #expect(item.allKeys() == ["tag"])
            #expect(item["tag"] as? String == tag)
            let subscription = CloudAlerts.subscription(tag: tag, name: "subscription")
            #expect(subscription.querySubscriptionOptions == .firesOnRecordCreation)
            let expected = NSPredicate(format: "tag == %@", tag)
            #expect(subscription.predicate.predicateFormat == expected.predicateFormat)
            #expect(expected.evaluate(with: ["tag": tag]))
            #expect(!expected.evaluate(with: ["tag": tag + "a"]))
            let alert = try #require(subscription.notificationInfo)
            #expect(alert.alertLocalizationKey == "PactNewRequest")
            #expect(alert.alertLocalizationArgs == nil)
            #expect(alert.desiredKeys?.isEmpty != false)
            #expect(alert.alertBody == nil)
            #expect(alert.category == nil)
        }

        @Test func aRevokedContactLosesBothDirectionsAndQueuesDeletion() throws {
            let id = Data([1])
            let other = Data([2])
            let subscription = AlertBook.Resource(owner: "account", name: "subscription")
            let destination = AlertBook.Destination(owner: "account", code: "private")
            var book = AlertBook()
            #expect(book.sending.isEmpty && book.receiving.isEmpty)
            book.sending[id] = destination
            book.sending[other] = destination
            book.receiving[id] = subscription
            book.retain([other])
            let saved = try JSONDecoder().decode(AlertBook.self, from: JSONEncoder().encode(book))
            #expect(saved.sending == [other: destination])
            #expect(saved.receiving.isEmpty)
            #expect(saved.subscriptions == [subscription])
            #expect(!String(reflecting: saved).contains("private"))
            #expect(!String(reflecting: destination).contains("private"))
        }

        @Test func cleanupRechecksTheCurrentQueueAfterSubscriptionCreation() {
            let id = Data([1])
            let item = AlertBook.Resource(owner: "alice", name: "pending")
            var book = AlertBook()
            book.subscriptions.insert(item)
            #expect(!book.canRemove(item, from: \.subscriptions, inFlight: [item]))
            book.subscriptions.remove(item)
            book.receiving[id] = item
            #expect(!book.canRemove(item, from: \.subscriptions, inFlight: []))
            book.stop(id)
            #expect(book.canRemove(item, from: \.subscriptions, inFlight: []))
            #expect(!book.canRemove(item, from: \.triggers, inFlight: []))
        }

        @Test func aLateCallbackCannotSendAfterAnAccountChangeOrOptOut() throws {
            let id = Data([1])
            let target = AlertBook.Destination(owner: "alice", code: "private")
            var book = AlertBook()
            book.sending[id] = target
            let wrong = AlertBook.Resource(owner: "other", name: "wrong")
            let record = AlertBook.Resource(owner: "alice", name: "first")
            let now = Date()
            #expect(throws: CloudAlerts.Failure.unavailable) {
                try book.reserve(id: id, target: target, now: now, record: wrong)
            }
            try book.reserve(id: id, target: target, now: now, record: record)
            let second = try #require(book.sending[id])
            #expect(throws: CloudAlerts.Failure.unavailable) {
                try book.reserve(
                    id: id,
                    target: second,
                    now: now.addingTimeInterval(59),
                    record: record
                )
            }
            book.sending.removeAll()
            #expect(throws: CloudAlerts.Failure.unavailable) {
                try book.reserve(
                    id: id,
                    target: second,
                    now: now.addingTimeInterval(60),
                    record: record
                )
            }
            #expect(book.triggers == [record])
        }
    }
#endif
