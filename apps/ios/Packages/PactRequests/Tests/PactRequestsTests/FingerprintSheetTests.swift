// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import PactCoreFFI
@testable import PactRequests

@MainActor
@Suite struct FingerprintSheetTests {
    private func contact(alias: String? = nil) -> SavedContact {
        SavedContact(
            id: Data([1]),
            name: "Nino Beridze iPhone",
            fingerprint:
                "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186",
            localAlias: alias
        )
    }

    /// The privacy cover hides a screen that is not in an active scene.
    private func sheet(marked: Int? = nil, alias: String? = nil) -> some View {
        let open = OpenFingerprint(contact(alias: alias))
        open.marked = marked
        return NavigationStack { FingerprintSheet(open: open) {}.content }
            .environment(\.scenePhase, .active)
    }

    @Test(arguments: SnapshotVariant.appearances + [.largeText, .russianLight, .russianLargeText])
    func theRowsAndTheMark(variant: SnapshotVariant) {
        assertScreen(sheet(marked: 3), variant, named: "fingerprint-sheet")
    }

    @Test func theLocalNameIsFirst() {
        assertScreen(sheet(alias: "Nino"), .light, named: "fingerprint-sheet-alias")
    }

    @Test func aNarrowScreenKeepsTheGroups() {
        assertScreen(sheet().frame(width: 320), .light, named: "fingerprint-sheet-narrow")
    }

    @Test func theLargestTextOnANarrowScreenKeepsTheGroups() {
        let screen = sheet().frame(width: 320).dynamicTypeSize(.accessibility5)
        assertScreen(screen, .largeText, named: "fingerprint-sheet-narrow-ax5")
    }

    @Test func theRightToLeftSheetKeepsTheOrderOfTheCode() {
        let screen = sheet(marked: 3).environment(\.layoutDirection, .rightToLeft)
        assertScreen(screen, .light, named: "fingerprint-sheet-rtl")
    }

    @Test func aSecondTapRemovesTheMark() {
        let open = OpenFingerprint(contact())
        open.mark(2)
        open.mark(3)
        #expect(open.marked == 3)
        open.mark(3)
        #expect(open.marked == nil)
    }

    @Test func aSelectedPartIsCopiedWithoutSpaces() throws {
        let view = FingerprintTextView()
        view.pasteboard = UIPasteboard.withUniqueName()
        defer { UIPasteboard.remove(withName: view.pasteboard.name) }
        view.show("2abb 36f1 76f5 4a93", font: .systemFont(ofSize: 20), color: .label)
        view.selectedRange = NSRange(location: 2, length: 10)
        view.copy(nil)
        #expect(view.pasteboard.string == "bb36f176")
    }
}
