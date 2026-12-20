// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CloudKit
    public import Foundation
    import PactCoreFFI
    import Synchronization
    import UIKit
    import UserNotifications

    struct AlertBook: Codable, CustomStringConvertible, CustomDebugStringConvertible {
        struct Destination: Codable, Equatable, CustomStringConvertible,
            CustomDebugStringConvertible
        {
            let owner: String
            let code: String
            var revision: UUID? = UUID()
            nonisolated var description: String { "Destination" }
            nonisolated var debugDescription: String { description }
        }

        struct Resource: Codable, Hashable {
            let owner: String
            let name: String
        }

        var sending: [Data: Destination] = [:]
        private var attempts: [Data: Date]?
        var receiving: [Data: Resource] = [:]
        var subscriptions: Set<Resource> = []
        var triggers: Set<Resource> = []

        nonisolated var description: String { "AlertBook" }
        nonisolated var debugDescription: String { description }

        mutating func retain(_ ids: Set<Data>) {
            attempts = attempts?.filter { ids.contains($0.key) }
            sending = sending.filter { ids.contains($0.key) }
            for id in receiving.keys where !ids.contains(id) { stop(id) }
        }

        func hasRetiredAttempts(active: Set<Data>) -> Bool {
            attempts.map { !active.isSuperset(of: $0.keys) } ?? false
        }

        func hasOtherOwner(for id: Data, account: String) -> Bool {
            [sending[id]?.owner, receiving[id]?.owner].contains { owner in
                guard let owner else { return false }
                return owner != account
            }
        }

        mutating func queueSubscription(id: Data, resource: Resource) throws {
            guard receiving[id] == nil, subscriptions.count + receiving.count < 64 else {
                throw CloudAlerts.Failure.unavailable
            }
            subscriptions.insert(resource)
        }

        func canRemove(
            _ item: Resource,
            from queue: KeyPath<AlertBook, Set<Resource>>,
            inFlight: Set<Resource>
        ) -> Bool {
            self[keyPath: queue].contains(item) && !inFlight.contains(item)
                && !receiving.values.contains(item)
        }

        mutating func stop(_ id: Data) {
            if let resource = receiving.removeValue(forKey: id) {
                subscriptions.insert(resource)
            }
        }

        mutating func reserve(
            id: Data,
            target: Destination,
            now: Date,
            record: Resource
        ) throws {
            guard let active = sending[id], active.revision == target.revision,
                active.code == target.code, active.owner == target.owner,
                target.owner == record.owner,
                attempts?[id].map({ now.timeIntervalSince($0) >= 60 }) ?? true,
                triggers.count < 64
            else { throw CloudAlerts.Failure.unavailable }
            if attempts == nil { attempts = [:] }
            attempts?[id] = now
            triggers.insert(record)
        }
    }

    /// Optional iPhone alerts. The signed app supplies a device-only Keychain item.
    public enum CloudAlerts {
        enum Failure: Error { case unavailable, permission }
        static var read: (() throws -> Data?)?
        private static var write: ((Data) throws -> Void)?
        private static var inFlight: Set<AlertBook.Resource> = []
        private static var cleaning = false
        private static var requested = false
        private nonisolated static let epoch = Mutex(UUID())
        private static var observer: (any NSObjectProtocol)?
        static var generation: UUID { epoch.withLock { $0 } }

        /// Install only for a trial build with the CloudKit entitlement.
        public static func install(
            read: @escaping () throws -> Data?,
            write: @escaping (Data) throws -> Void
        ) {
            if observer == nil {
                observer = NotificationCenter.default.addObserver(
                    forName: .CKAccountChanged,
                    object: nil,
                    queue: nil
                ) { _ in
                    epoch.withLock { $0 = UUID() }
                }
            }
            self.read = read
            self.write = write
            guard let book = try? load() else { return }
            if !book.receiving.isEmpty { UIApplication.shared.registerForRemoteNotifications() }
            if !book.subscriptions.isEmpty || !book.triggers.isEmpty {
                Task { await clean() }
            }
        }

        static func load() throws -> AlertBook {
            guard let read else { throw Failure.unavailable }
            guard let data = try read() else { return AlertBook() }
            return try JSONDecoder().decode(AlertBook.self, from: data)
        }

        static func update(_ change: (inout AlertBook) throws -> Void) throws {
            guard let write else { throw Failure.unavailable }
            var book = try load()
            try change(&book)
            try write(JSONEncoder().encode(book))
        }

        static func reconcile(contacts: [SavedContact]) {
            guard let book = try? load() else { return }
            let ids = Set(contacts.map(\.id))
            if !ids.isSuperset(of: book.sending.keys) || !ids.isSuperset(of: book.receiving.keys)
                || book.hasRetiredAttempts(active: ids)
            {
                try? update { $0.retain(ids) }
            }
            Task { await clean() }
        }

        private static var container: CKContainer {
            CKContainer(identifier: "iCloud.dev.po4yka.pact")
        }

        static func account() async throws -> String {
            guard try await container.accountStatus() == .available else {
                throw Failure.unavailable
            }
            return try await container.userRecordID().recordName
        }

        static func subscription(tag: String, name: String) -> CKQuerySubscription {
            let item = CKQuerySubscription(
                recordType: "PactAlert",
                predicate: NSPredicate(format: "tag == %@", tag),
                subscriptionID: name,
                options: .firesOnRecordCreation
            )
            let info = CKSubscription.NotificationInfo()
            info.alertLocalizationKey = "PactNewRequest"
            info.desiredKeys = []
            item.notificationInfo = info
            return item
        }

        static func trigger(tag: String, name: String) -> CKRecord {
            let record = CKRecord(recordType: "PactAlert", recordID: CKRecord.ID(recordName: name))
            record["tag"] = tag
            return record
        }

        static func receive(
            id: Data,
            tag: String,
            current: () -> Bool
        ) async throws {
            let start = generation
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            guard
                RequestNotifications.alertStatus(
                    settings.authorizationStatus,
                    settings.alertSetting
                ) == .authorized
            else { throw Failure.permission }
            let owner = try await account()
            guard current(), start == generation else { throw Failure.unavailable }
            let resource = AlertBook.Resource(owner: owner, name: UUID().uuidString)
            try update { try $0.queueSubscription(id: id, resource: resource) }
            inFlight.insert(resource)
            defer { inFlight.remove(resource) }
            let item = subscription(tag: tag, name: resource.name)
            _ = try await container.publicCloudDatabase.save(item)
            guard current(), try await account() == owner, current(), start == generation else {
                throw Failure.unavailable
            }
            try update {
                guard $0.receiving[id] == nil else { throw Failure.unavailable }
                $0.subscriptions.remove(resource)
                $0.receiving[id] = resource
            }
            UIApplication.shared.registerForRemoteNotifications()
        }

        static func enableSending(id: Data, code: String, current: () -> Bool) async throws {
            let start = generation
            let owner = try await account()
            guard current(), start == generation else { throw Failure.unavailable }
            try update {
                guard $0.sending[id] == nil else { throw Failure.unavailable }
                $0.sending[id] = AlertBook.Destination(owner: owner, code: code)
            }
        }

        static func notifyIfEnabled(
            relationshipId id: Data,
            packet: Data,
            directory: SavedInbox
        ) {
            let start = generation
            guard let target = try? load().sending[id] else { return }
            let opened = directory.transferGeneration
            Task { [weak directory] in
                guard let owner = try? await account(), owner == target.owner, start == generation,
                    let directory, directory.transferGeneration == opened
                else { return }
                let action = PortableAction.notificationTag(id, target.code, packet)
                guard
                    case .notificationTag(let tag?) = await directory.readOperation(action),
                    start == generation, UIApplication.shared.applicationState == .active
                else { return }
                let record = AlertBook.Resource(owner: owner, name: UUID().uuidString)
                do {
                    try update {
                        try $0.reserve(id: id, target: target, now: Date(), record: record)
                    }
                } catch { return }
                inFlight.insert(record)
                _ = try? await container.publicCloudDatabase.save(
                    trigger(tag: tag, name: record.name)
                )
                inFlight.remove(record)
                await clean()
            }
        }

        static func clean() async {
            requested = true
            guard !cleaning else { return }
            cleaning = true
            defer { cleaning = false }
            while requested {
                requested = false
                await removePending()
            }
        }

        private static func removePending() async {
            let start = generation
            guard let book = try? load(),
                !book.subscriptions.isEmpty || !book.triggers.isEmpty
            else { return }
            guard let owner = try? await account(), generation == start else { return }
            await remove(book.subscriptions, from: \.subscriptions, owner: owner, start: start) {
                _ = try await container.publicCloudDatabase.deleteSubscription(withID: $0)
            }
            await remove(book.triggers, from: \.triggers, owner: owner, start: start) {
                _ = try await container.publicCloudDatabase.deleteRecord(
                    withID: CKRecord.ID(recordName: $0)
                )
            }
        }

        private static func remove(
            _ items: Set<AlertBook.Resource>,
            from queue: WritableKeyPath<AlertBook, Set<AlertBook.Resource>>,
            owner: String,
            start: UUID,
            delete: (String) async throws -> Void
        ) async {
            for item in items where item.owner == owner {
                guard generation == start else { return }
                guard (try? load().canRemove(item, from: queue, inFlight: inFlight)) == true
                else { continue }
                do {
                    try await delete(item.name)
                } catch {
                    guard (error as? CKError)?.code == .unknownItem else { continue }
                }
                guard generation == start else { return }
                try? update { $0[keyPath: queue].remove(item) }
            }
        }
    }
#endif
