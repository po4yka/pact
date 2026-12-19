// SPDX-License-Identifier: MPL-2.0

import SwiftUI
import Testing
import UIKit

@testable import PactRequests

/// A group of a comparison is read character by character, so it must show
/// in full at each text size. The narrowest phone of iOS 27 is 375 pt wide
/// (iPhone SE 3rd generation). In a compact width `PairingPage` has a
/// horizontal inset of 16 pt and `PairingCard` of 20 pt, so the text of a
/// card has 303 pt.
@MainActor
struct PairingRowLabelTests {
    private static let narrowestCardText: CGFloat =
        375 - 2 * PairingPage<EmptyView>.margin(.compact) - 2 * 20
    /// A group of the core has 8 hexadecimal characters.
    private static let group = "ffffffff"

    private func idealSize(_ view: some View, _ size: DynamicTypeSize) -> CGSize {
        let host = UIHostingController(
            rootView: view.fixedSize().environment(\.dynamicTypeSize, size)
        )
        return host.sizeThatFits(
            in: CGSize(width: CGFloat.greatestFiniteMagnitude, height: .greatestFiniteMagnitude)
        )
    }

    /// At the largest text size the group has a line of its own, and its
    /// full size fits the card on the narrowest phone: it does not wrap, and
    /// it does not become smaller or shorter.
    @Test func aGroupFitsTheNarrowestCardAtTheLargestTextSize() {
        let width = idealSize(
            Text(verbatim: Self.group).font(PairingRowLabel.groupFont),
            .accessibility5
        ).width
        #expect(width > 0)
        #expect(width <= Self.narrowestCardText)
    }

    /// The label at the largest text size and the width of the narrowest
    /// card has the height of two lines (number and mark, then the group),
    /// not of a group that wraps.
    @Test func theLabelHasTwoLinesAtTheLargestTextSize() {
        let label = PairingRowLabel(number: 16, group: Self.group, marked: true)
        let host = UIHostingController(
            rootView: label.environment(\.dynamicTypeSize, .accessibility5)
        )
        let fitted = host.sizeThatFits(
            in: CGSize(width: Self.narrowestCardText, height: .greatestFiniteMagnitude)
        )
        let groupLine = idealSize(
            Text(verbatim: Self.group).font(PairingRowLabel.groupFont),
            .accessibility5
        ).height
        let numberLine = idealSize(
            HStack {
                Text(verbatim: "Row 16")
                Image(systemName: "checkmark.circle.fill")
            },
            .accessibility5
        ).height
        #expect(fitted.width <= Self.narrowestCardText)
        #expect(fitted.height <= numberLine + 4 + groupLine + 1)
    }
}
