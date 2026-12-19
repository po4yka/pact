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

        @Test func scanningTheSameCodeCannotReviveAnOldCallback() throws {
            let id = Data([1])
            let target = AlertBook.Destination(owner: "alice", code: "private")
            var book = AlertBook()
            book.sending[id] = AlertBook.Destination(owner: "alice", code: "private")
            #expect(throws: CloudAlerts.Failure.unavailable) {
                try book.reserve(
                    id: id,
                    target: target,
                    now: Date(),
                    record: AlertBook.Resource(owner: "alice", name: "stale")
                )
            }
            #expect(book.triggers.isEmpty)
        }

        @Test func offlineRemovalAlwaysHasRoomForActiveSubscriptions() throws {
            let active = Data([1])
            var book = AlertBook()
            book.receiving[active] = AlertBook.Resource(owner: "alice", name: "active")
            for index in 0..<63 {
                let resource = AlertBook.Resource(owner: "alice", name: String(index))
                try book.queueSubscription(id: Data([2]), resource: resource)
            }
            #expect(throws: CloudAlerts.Failure.unavailable) {
                try book.queueSubscription(
                    id: Data([2]),
                    resource: AlertBook.Resource(owner: "alice", name: "extra")
                )
            }
            book.stop(active)
            #expect(book.subscriptions.count == 64)
        }

        @Test func theAccountMustMatchBothDirectionsOfTheSelectedRelationship() {
            let id = Data([1])
            var book = AlertBook()
            book.sending[id] = AlertBook.Destination(owner: "alice", code: "private")
            #expect(!book.hasOtherOwner(for: id, account: "alice"))
            #expect(book.hasOtherOwner(for: id, account: "bob"))
            book.receiving[id] = AlertBook.Resource(owner: "bob", name: "subscription")
            #expect(book.hasOtherOwner(for: id, account: "alice"))
            #expect(book.hasOtherOwner(for: id, account: "bob"))
            #expect(!book.hasOtherOwner(for: Data([2]), account: "alice"))
        }

        @Test func replacingAnInvitationKeepsTheRateLimitAcrossRestarts() throws {
            let id = Data([1])
            let original = AlertBook.Destination(owner: "alice", code: "first")
            let replacement = AlertBook.Destination(owner: "alice", code: "next")
            let record = AlertBook.Resource(owner: "alice", name: "attempt")
            let now = Date(timeIntervalSince1970: 100)
            var book = AlertBook()
            book.sending[id] = original
            try book.reserve(id: id, target: original, now: now, record: record)
            book.sending[id] = nil
            let saved = try JSONEncoder().encode(book)
            var reopened = try JSONDecoder().decode(AlertBook.self, from: saved)
            reopened.sending[id] = replacement
            #expect(throws: CloudAlerts.Failure.unavailable) {
                try reopened.reserve(
                    id: id,
                    target: replacement,
                    now: now.addingTimeInterval(59),
                    record: record
                )
            }
            try reopened.reserve(
                id: id,
                target: replacement,
                now: now.addingTimeInterval(60),
                record: record
            )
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
