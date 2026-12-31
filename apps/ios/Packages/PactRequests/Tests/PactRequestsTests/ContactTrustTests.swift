// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    @testable import PactCoreFFI
    import Testing

    @testable import PactRequests

    struct ContactTrustTests {
        @Test func searchMatchesTurkishDottedAndDotlessI() {
            let contact = SavedContact(id: Data([1]), name: "İpek Işık", fingerprint: "AB")
            for query in ["ipek", "İPEK", "ışık", "IŞIK", "isik"] {
                #expect(
                    DirectoryFilter.all.includes(
                        contact,
                        trust: .empty,
                        paused: false,
                        query: query
                    )
                )
            }
        }

        @Test func aRemoteContactAfterItsWaitIsNotLimitedToContactChecks() {
            var contact = SavedContact(
                id: Data([1]),
                name: "Phone",
                fingerprint: "AB",
                remote: "Chat"
            )
            contact.requestKinds = [.contactCheck, .claimConfirmation]
            #expect(
                DirectoryFilter.ordinary.includes(
                    contact,
                    trust: .empty,
                    paused: false,
                    query: "Phone"
                )
            )
            #expect(
                !DirectoryFilter.checksOnly.includes(
                    contact,
                    trust: .empty,
                    paused: false,
                    query: "Phone"
                )
            )
        }

        @Test func searchUsesNamesAndFullFingerprintsButDoesNotBypassAccess() {
            let id = Data([1])
            let contact = SavedContact(
                id: id,
                name: "Phone",
                fingerprint: "AB CD 42",
                remote: "Chat",
                localAlias: "Иван"
            )
            for query in ["phone", "ивАН", "abcd42"] {
                #expect(
                    DirectoryFilter.checksOnly.includes(
                        contact,
                        trust: .empty,
                        paused: false,
                        query: query
                    )
                )
            }
            #expect(
                !DirectoryFilter.ordinary.includes(
                    contact,
                    trust: .empty,
                    paused: false,
                    query: "Phone"
                )
            )
            #expect(
                !DirectoryFilter.checksOnly.includes(
                    contact,
                    trust: .empty,
                    paused: true,
                    query: "Иван"
                )
            )
            #expect(
                DirectoryFilter.paused.includes(contact, trust: .empty, paused: true, query: "42")
            )
            #expect(
                !DirectoryFilter.all.includes(
                    contact,
                    trust: .empty,
                    paused: false,
                    query: "missing"
                )
            )
        }

        @Test func historyKeepsTheRemoteRouteAfterAnInPersonUpgrade() {
            let phone = SavedContact(id: Data([2]), name: "Phone", fingerprint: "AA")
            let other = SavedContact(id: Data([3]), name: "Phone", fingerprint: "BB")
            func record(_ id: Data, _ device: SavedContact, remote: String? = nil) -> JournalRecord
            {
                JournalRecord(
                    relationship: id,
                    device: device.name,
                    fingerprint: device.fingerprint,
                    incoming: false,
                    created: .now,
                    status: .cancelled,
                    intent: .contactCheck,
                    extra: nil,
                    payment: nil,
                    remote: remote
                )
            }
            let previous = Data([1])
            let snapshot = JournalSnapshot(
                contacts: [phone, other],
                hasIdentity: true,
                records: [
                    record(phone.id, phone),
                    record(other.id, other),
                    record(previous, phone, remote: "Signal"),
                ],
                selected: nil,
                pausedRelationship: nil,
                recoveryTasks: [],
                revocation: nil,
                revocationPreview: nil
            )
            let history = snapshot.history(for: phone)
            #expect(history.map(\.relationship) == [phone.id, previous])
            #expect(history.last?.remote == "Signal")
        }

        @Test func aPendingKeyChangePausesOnlyTheAffectedContactBeforeSelection() {
            let first = SavedContact(id: Data([1]), name: "A", fingerprint: "11")
            let second = SavedContact(id: Data([2]), name: "B", fingerprint: "22")
            let snapshot = JournalSnapshot(
                contacts: [first, second],
                hasIdentity: true,
                records: [],
                selected: nil,
                pausedRelationship: nil,
                recoveryTasks: [
                    RecoveryTask(relationship: first.id, kind: .rotation),
                    RecoveryTask(relationship: second.id, kind: .review),
                ],
                revocation: nil,
                revocationPreview: nil
            )
            #expect(snapshot.rotating(first))
            #expect(!snapshot.rotating(second))
        }

        private func history(
            version: UInt64,
            revocationOnly: Bool = false,
            events: [TrustEvent] = []
        ) -> TrustHistory {
            TrustHistory(
                primaryID: "A",
                primaryName: "Primary",
                secondaryID: "B",
                secondaryName: "Linked",
                canManage: true,
                revocationOnly: revocationOnly,
                localSecondary: false,
                status: .current,
                version: version,
                events: events
            )
        }

        @Test func previewIncludesStoredUpdatesThatFillingTheGapWouldActivate() {
            let later = TrustEvent(version: 4, permission: .revoked, packet: Data([4]))
            let incoming = TrustEvent(version: 3, permission: .checks, packet: Data([3]))
            let preview = history(version: 4, events: [later, incoming])
            let queued = preview.queuedEvents(in: [history(version: 2, events: [later])])
            #expect(queued.map(\.permission) == [.revoked])
            #expect(preview.queuedEvents(in: [history(version: 4)]).isEmpty)
        }

        @Test func aReservedRevocationCannotBeUsedForAnOrdinaryPolicyChange() {
            let link = history(version: 65, revocationOnly: true)
            #expect(link.availableChanges == [.revoked])
        }

        @Test func changesThatSuspendARequestStayVisibleUntilResolved() {
            for status in [TrustHistory.Status.missing, .rollback, .conflict] {
                #expect(ContactTrust.suspended(status, permission: .full))
            }
            #expect(ContactTrust.suspended(.blocked, permission: .revoked))
            #expect(!ContactTrust.suspended(.blocked, permission: .linked))
            #expect(!ContactTrust.suspended(.current, permission: .checks))
            #expect(!ContactTrust.suspended(.current, permission: .full))
        }
    }
#endif
