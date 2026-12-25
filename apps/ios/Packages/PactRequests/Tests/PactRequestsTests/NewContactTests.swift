// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import SwiftUI
    import Synchronization
    import Testing
    import UIKit

    @testable import PactRequests

    @MainActor
    struct NewContactTests {
        private let session = FakeJournalSession(
            contacts: [savedContact(1), savedContact(2)],
            hasIdentity: true
        )

        /// The directory after a pairing that added contact 3.
        private func paired() async throws -> SavedInbox {
            session.state.withLock { $0.next = savedContact(3) }
            let model = SavedInbox(session: session)
            await model.update(.list)
            await model.update(.pair)
            let pairing = try #require(model.pairing)
            pairing.person.select(.unknown)
            await PairingModelTests.startAndShowTheLastCode(pairing)
            await pairing.finish()
            for _ in 0..<1_000 where model.newContact == nil { await Task.yield() }
            return model
        }

        @Test func onlyTheAddedContactIsNew() async throws {
            let model = try await paired()
            #expect(model.pairing == nil)
            #expect(model.snapshot?.contacts.count == 3)
            #expect(model.newContact == Data([3]))
        }

        @Test func theArrivalShowsOneTime() async throws {
            let model = try await paired()
            #expect(model.takeArrival() == Data([3]))
            #expect(model.takeArrival() == nil)
            #expect(model.newContact == Data([3]))
        }

        @Test func theNextOperationEndsTheMark() async throws {
            let model = try await paired()
            await model.update(.list)
            #expect(model.newContact == nil)
        }

        @Test func aLockEndsTheMark() async throws {
            let model = try await paired()
            model.lock()
            #expect(model.newContact == nil)
        }

        @Test func aClosedPairingMarksNoContact() async throws {
            let model = SavedInbox(session: session)
            await model.update(.list)
            await model.update(.pair)
            await (try #require(model.pairing)).close()
            await model.update(.list)
            #expect(model.snapshot?.contacts.count == 2)
            #expect(model.newContact == nil)
            #expect(model.takeArrival() == nil)
        }

        /// The device name and fingerprint each fit on one line. The label that
        /// identifies the device name as self-reported needs a second line.
        @Test func theDeviceLabelWrapsInACompactRow() {
            let identity = DeviceIdentity(name: "Test", fingerprint: "0000")
                .lineLimit(1)
                .environment(\.locale, Locale(identifier: "en"))
                .environment(\.dynamicTypeSize, .accessibility4)
            let host = UIHostingController(rootView: identity)
            let compact = host.sizeThatFits(in: CGSize(width: 340, height: 1_000))
            let wide = host.sizeThatFits(in: CGSize(width: 900, height: 1_000))
            #expect(compact.height > wide.height)
            #expect(compact.width <= 340)
        }

        /// The highlight is a gray without a tone (DESIGN.md §2.1), and the text of the row keeps
        /// the contrast ratio 7:1 on it.
        @Test(arguments: [UIUserInterfaceStyle.light, .dark])
        func theHighlightIsNeutralAndKeepsTheContrast(style: UIUserInterfaceStyle) {
            let traits = UITraitCollection(userInterfaceStyle: style)
            let gray = components(UIColor(NewContact.highlight), traits)
            #expect((gray.max() ?? 1) - (gray.min() ?? 0) < 0.03)
            let text = luminance(components(.label, traits))
            let back = luminance(gray)
            #expect((max(text, back) + 0.05) / (min(text, back) + 0.05) >= 7)
            #expect(gray != components(UIColor(NewContact.row), traits))
        }

        private func components(_ color: UIColor, _ traits: UITraitCollection) -> [Double] {
            let resolved = Color(uiColor: color.resolvedColor(with: traits))
                .resolve(in: EnvironmentValues())
            return [Double(resolved.red), Double(resolved.green), Double(resolved.blue)]
        }

        private func luminance(_ rgb: [Double]) -> Double {
            let linear = rgb.map { $0 <= 0.04045 ? $0 / 12.92 : pow(($0 + 0.055) / 1.055, 2.4) }
            return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
        }

        @Test(arguments: SnapshotVariant.all)
        func theNewContactIsHighlighted(variant: SnapshotVariant) {
            let list = List {
                Section {
                    DeviceIdentity(
                        name: "Pixel of Anna",
                        fingerprint: "0000 0001",
                        large: false,
                        copies: true
                    )
                    .newContactRow(Data([1]), new: Data([2]), highlighted: Data([2]))
                }
                Section {
                    Group {
                        VStack(alignment: .leading, spacing: 6) {
                            DeviceIdentity(
                                name: "iPhone of Boris",
                                fingerprint: "0000 0002",
                                large: false,
                                copies: true
                            )
                            NewContactLabel()
                        }
                        Button("Open requests") {}
                    }
                    .newContactRow(Data([2]), new: Data([2]), highlighted: Data([2]))
                }
            }
            assertScreen(list, variant, named: "directory-new-contact")
        }
    }
#endif
