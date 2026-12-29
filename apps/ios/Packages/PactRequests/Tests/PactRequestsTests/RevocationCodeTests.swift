// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import CryptoKit
    import Foundation
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    /// The screen with the signed revocation of this phone.
    @MainActor
    struct RevocationCodeTests {
        private static let fingerprint =
            "b7e2194d 0c6fa853 e1d4702b 95a83cf6 3f07be61 d85c2a9e 460b71fd c29e853a"

        /// The core reads the frame of the file, but the signatures have no meaning.
        private static let code: Data = {
            func bytes(_ value: UInt8, _ count: Int) -> [UInt8] {
                [0x58, UInt8(count)] + [UInt8](repeating: value, count: count)
            }
            let bundle: [UInt8] = [0x82, 1] + bytes(3, 64)
            let event = [0x82, 0x77] + Array("Pact/Trial/TrustEvent/1".utf8) + bundle
            var message = [0x8B, 0x78, 25] + Array("Pact/Trial/SignedObject/1".utf8)
            message += [1, 1, 4, 1] + bytes(1, 64) + bytes(2, 32) + bytes(0, 32) + bytes(0, 32)
            message += bundle + [0x82, 1, 0x58, 64] + Array(SHA512.hash(data: Data(event)))
            var file: [UInt8] = [0x82, 0, 0xA3, 0, 0x59]
            file += [UInt8(message.count >> 8), UInt8(message.count & 0xFF)] + message
            file += [1] + bytes(4, 64) + [2, 0x59, 0x12, 0x13]
            return Data(file + [UInt8](repeating: 5, count: 4627))
        }()

        private func model(_ code: Data?) async -> SavedInbox {
            let session = FakeJournalSession(contacts: [savedContact(1)], hasIdentity: true)
            session.state.withLock { $0.revocation = code }
            let model = SavedInbox(session: session)
            await model.update(.list)
            if code != nil { await model.update(.createRevocation) }
            return model
        }

        private func screen(_ code: Data?) async -> some View {
            RevocationCodeScreen(
                model: await model(code),
                enlarge: { _ in },
                close: {},
                fingerprint: Self.fingerprint
            )
            .environment(\.nearbyScanner, PairingScanner { _ in EmptyView() })
        }

        @Test func theFileHasTheFrameOfARevocation() throws {
            let file = try TrialTransfer.file(Self.code, revocation: true)
            #expect(try TrialTransfer(file: file).revocation)
        }

        @Test(arguments: SnapshotVariant.all)
        func theWaysToSaveAndSendTheCode(variant: SnapshotVariant) async {
            assertScreen(await screen(Self.code), variant, named: "revocation-code")
        }

        @Test(arguments: SnapshotVariant.all)
        func aPhoneWithoutACode(variant: SnapshotVariant) async {
            assertScreen(await screen(nil), variant, named: "revocation-code-create")
        }

        @Test func theLargeFingerprintNamesThisPhone() {
            let open = OpenFingerprint(thisPhone: Self.fingerprint)
            let sheet = NavigationStack { FingerprintSheet(open: open) {}.content }
                .environment(\.scenePhase, .active)
            assertScreen(sheet, .light, named: "fingerprint-sheet-this-phone")
        }

        @Test func eachWayIsThereOnlyWithACode() async throws {
            let ways = [
                "Save printable emergency copy", "Save a .pact file", "Share code for safekeeping",
                "Share a .pact file", "Send via Bluetooth",
            ]
            func shown(_ code: Data?) async throws -> [String] {
                let labels = try accessibilityLabels(of: await screen(code), height: 1800)
                return ways.filter { way in labels.contains { $0.hasPrefix(way) } }
            }
            #expect(try await shown(Self.code) == ways)
            #expect(try await shown(nil).isEmpty)
        }

        @Test func theCodeStaysUntilTheLock() async {
            let model = await model(Self.code)
            await model.update(.list)
            #expect(model.snapshot?.revocation == nil)
            #expect(model.ownRevocation == Self.code)
            model.lock()
            #expect(model.ownRevocation == nil)
            await model.update(.list)
            #expect(model.ownRevocation == nil)
        }
    }
#endif
