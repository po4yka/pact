// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Testing

    @testable import PactCoreFFI

    /// The pairing in person across restarts of the application.
    extension JournalTests {
        /// The first pairing saves the name in the card of the device. The journal keeps the card,
        /// so a later pairing after a restart has the first name.
        @Test func theFirstDeviceNameStaysAfterARestart() async throws {
            let a = try await open(true)
            _ = try await a.perform(.pair)
            _ = try await a.startPairing(deviceName: "Anna’s iPhone", choice: .newContact)
            try await a.closePairing()
            a.lock()
            let reopened = try await open(true)
            #expect(try await reopened.perform(.pair).hasIdentity)
            let first = try await reopened.startPairing(
                deviceName: "Other name",
                choice: .newContact
            )
            let b = try await open(false)
            _ = try await b.perform(.pair)
            let second = try await b.joinPairing(
                deviceName: "B",
                choice: .newContact,
                packet: first.packet
            )
            #expect(second.peerName == "Anna’s iPhone")
        }

        /// A restart after each code gives the same step with the same bytes.
        @Test func aPairingContinuesAfterARestartOfEachPhone() async throws {
            let a = try await open(true)
            let first = try await a.startPairing(deviceName: "A", choice: .newContact)
            a.lock()
            let b = try await open(false)
            let second = try await b.joinPairing(
                deviceName: "B",
                choice: .newContact,
                packet: first.packet
            )
            b.lock()
            let nextA = try await open(true)
            #expect(try await nextA.currentPairing() == first)
            _ = try await nextA.receivePairing(second.packet)
            let third = try await nextA.confirmPairing()
            nextA.lock()
            let nextB = try await open(false)
            #expect(try await nextB.currentPairing() == second)
            _ = try await nextB.receivePairing(third.packet)
            let fourth = try await nextB.confirmPairing()
            let lastA = try await open(true)
            #expect(try await lastA.currentPairing() == third)
            _ = try await lastA.receivePairing(fourth.packet)
            let fifth = try await lastA.confirmPairing()
            #expect(try await nextB.receivePairing(fifth.packet).stage == .complete)
            #expect(try await lastA.perform(.list).contacts.count == 1)
            #expect(try await nextB.perform(.list).contacts.count == 1)
        }
    }
#endif
