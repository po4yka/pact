// SPDX-License-Identifier: MPL-2.0

import PactDesign
import SwiftUI
import Testing
import UIKit

@testable import PactCoreFFI
@testable import PactRequests

@MainActor
@Suite struct FingerprintComparisonTests {
    private nonisolated static let saved =
        "2abb36f1 76f54a93 9dff487d 7f9d6ac1 52d0a354 a0cad884 8b696dce 99ee1186"
    private nonisolated static let oneRow = saved.replacing("7f9d6ac1", with: "7f9b6ac1")
    private nonisolated static let allRows = String(repeating: "0123456789abcdef", count: 4)

    private func sheet() -> OpenFingerprint {
        OpenFingerprint(
            SavedContact(
                id: Data([1]),
                name: "Nino Beridze iPhone",
                fingerprint: Self.saved,
                localAlias: nil
            )
        )
    }

    private func screen(_ open: OpenFingerprint) -> some View {
        NavigationStack { FingerprintComparisonScreen(open: open) {} }
    }

    @Test(arguments: [
        saved,
        saved.uppercased(),
        "\n" + saved.replacing(" ", with: "\n") + "\t",
        saved.map(String.init).joined(separator: " "),
    ])
    func spacesLinesAndCaseDoNotCount(text: String) throws {
        let comparison = try #require(FingerprintComparison(saved: Self.saved, pasted: text))
        #expect(comparison.differentRows.isEmpty)
        #expect(comparison.status.role == .neutral)
    }

    @Test func eachDifferentRowIsNamed() throws {
        let one = try #require(FingerprintComparison(saved: Self.saved, pasted: Self.oneRow))
        #expect(one.differentRows == [2])
        #expect(one.status.role == .rejected)
        let all = try #require(FingerprintComparison(saved: Self.saved, pasted: Self.allRows))
        #expect(all.differentRows == [1, 2, 3, 4])
    }

    @Test(arguments: [
        "", "2abb36f1", saved + "0", String(saved.dropLast()), String(saved.dropLast()) + "g",
        String(saved.dropLast()) + "\u{FF16}", "Code: " + saved,
    ])
    func aTextThatIsNotAFullCodeHasNoResult(text: String) {
        #expect(FingerprintComparison(saved: Self.saved, pasted: text) == nil)
        let open = sheet()
        open.compare(text, copiedFromPact: false)
        #expect(open.pasted == .notFullCode)
        #expect(!open.showsComparison)
    }

    @Test func aCopyOfPactIsNotCompared() {
        let open = sheet()
        open.compare(Self.saved, copiedFromPact: true)
        #expect(open.pasted == .copiedFromPact)
        #expect(!open.showsComparison)
    }

    @Test func aWrongPasteRemovesTheEarlierResult() {
        let open = sheet()
        open.compare(Self.saved, copiedFromPact: false)
        #expect(open.showsComparison)
        open.compare("2abb", copiedFromPact: false)
        #expect(open.pasted == .notFullCode)
    }

    @Test func thisPhoneHasNoComparison() {
        let open = OpenFingerprint(thisPhone: Self.saved)
        open.compare(Self.saved, copiedFromPact: false)
        #expect(!open.canCompare)
        #expect(open.pasted == nil)
    }

    @Test func pactKnowsItsOwnCopyUntilTheNextCopy() {
        let pasteboard = UIPasteboard.withUniqueName()
        defer { UIPasteboard.remove(withName: pasteboard.name) }
        FingerprintClip(Self.saved).write(to: pasteboard)
        #expect(FingerprintClip.isLast(on: pasteboard))
        pasteboard.string = Self.saved
        #expect(!FingerprintClip.isLast(on: pasteboard))
    }

    @Test(arguments: SnapshotVariant.appearances + [.largeText, .russianLight])
    func theCodesMatch(variant: SnapshotVariant) {
        let open = sheet()
        open.compare(Self.saved, copiedFromPact: false)
        assertScreen(screen(open), variant, named: "fingerprint-match")
    }

    @Test(arguments: SnapshotVariant.appearances + [.largeText, .russianLight])
    func oneRowIsDifferent(variant: SnapshotVariant) {
        let open = sheet()
        open.compare(Self.oneRow, copiedFromPact: false)
        assertScreen(screen(open), variant, named: "fingerprint-one-row")
    }

    @Test func allRowsAreDifferent() {
        let open = sheet()
        open.compare(Self.allRows, copiedFromPact: false)
        assertScreen(screen(open), .light, named: "fingerprint-all-rows")
    }

    @Test func theLargestTextOnANarrowScreenKeepsTheGroups() {
        let open = sheet()
        open.compare(Self.oneRow, copiedFromPact: false)
        let view = screen(open).frame(width: 320).dynamicTypeSize(.accessibility5)
        assertScreen(view, .largeText, named: "fingerprint-one-row-narrow-ax5")
    }

    @Test func theRightToLeftResultKeepsTheOrderOfTheCodes() {
        let open = sheet()
        open.compare(Self.oneRow, copiedFromPact: false)
        let view = screen(open).environment(\.layoutDirection, .rightToLeft)
        assertScreen(view, .light, named: "fingerprint-one-row-rtl")
    }

    @Test func theProblemIsBelowThePasteControl() {
        let open = sheet()
        open.compare("2abb", copiedFromPact: false)
        let view = NavigationStack { FingerprintSheet(open: open) {}.content }
            .environment(\.scenePhase, .active)
        assertScreen(view, .light, named: "fingerprint-sheet-not-full")
    }
}
