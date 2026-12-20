// SPDX-License-Identifier: MPL-2.0

import Foundation
import PactCoreFFI
import SnapshotTesting
import SwiftUI
import UIKit

/// The time of the snapshots. Each deadline is relative to it.
let snapshotNow = Date(timeIntervalSince1970: 1_800_000_000)

let claimText = PaymentClaimText(
    amount: "120.00\u{00A0}GEL",
    currencyCode: "GEL",
    payeeName: "Nino Beridze",
    account: "GE29 NB00 0000 0101 9049 17",
    purpose: "Rent for December, the flat on the second floor"
)

/// A review with the values of the first approval of a payment claim.
func sampleReview(
    terms: ApprovalTerms = .claimConfirmation(claimText),
    requester: String = "Boris",
    device: String = "iPhone of Boris",
    fingerprint: String? = nil,
    trust: RequesterTrust = .verified,
    freshness: ApprovalFreshness = .interactive,
    reference: Date = snapshotNow,
    expiresIn: TimeInterval = 14 * 60 + 30,
    keyDataCurrent: Bool = true,
    decisions: [ApprovalDecision] = [.approve, .decline],
    prompts: Int = 1,
    firstApprovalCommitted: Bool = false
) -> ApprovalReview {
    ApprovalReview(
        operationID: OperationID(bytes: Data([1])),
        requester: requester,
        requesterDevice: device,
        requesterTrust: trust,
        terms: terms,
        freshness: freshness,
        expiresAt: reference.addingTimeInterval(expiresIn),
        keyDataCurrent: keyDataCurrent,
        permittedDecisions: decisions,
        authorizationPrompts: prompts,
        firstApprovalCommitted: firstApprovalCommitted,
        trustedConfirmationRequired: false,
        requesterFingerprint: fingerprint
    )
}

/// One appearance, text size, and language of a snapshot.
nonisolated struct SnapshotVariant: Sendable {
    let name: String
    let dark: Bool
    let largeText: Bool
    let russian: Bool

    static let light = SnapshotVariant(name: "light", dark: false, largeText: false, russian: false)
    static let dark = SnapshotVariant(name: "dark", dark: true, largeText: false, russian: false)
    static let largeText = SnapshotVariant(
        name: "ax2",
        dark: false,
        largeText: true,
        russian: false
    )
    static let russianLight = SnapshotVariant(
        name: "ru-light",
        dark: false,
        largeText: false,
        russian: true
    )
    static let russianDark = SnapshotVariant(
        name: "ru-dark",
        dark: true,
        largeText: false,
        russian: true
    )
    static let russianLargeText = SnapshotVariant(
        name: "ru-ax2",
        dark: false,
        largeText: true,
        russian: true
    )
    static let appearances: [SnapshotVariant] = [.light, .dark]
    static let all: [SnapshotVariant] = [
        .light, .dark, .largeText, .russianLight, .russianDark, .russianLargeText,
    ]
}

/// Records or checks the snapshot of `screen`. The screen is tall, so that
/// the whole list is visible, down to the decision bar.
@MainActor
func assertScreen<Screen: View>(
    _ screen: Screen,
    _ variant: SnapshotVariant,
    named name: String,
    file: StaticString = #filePath,
    testName: String = #function,
    line: UInt = #line
) {
    let traits = UITraitCollection { traits in
        traits.userInterfaceIdiom = .phone
        traits.displayScale = 3
        traits.horizontalSizeClass = .compact
        traits.verticalSizeClass = .regular
        traits.userInterfaceStyle = variant.dark ? .dark : .light
        traits.preferredContentSizeCategory = variant.largeText ? .accessibilityLarge : .large
    }
    let device = ViewImageConfig(
        safeArea: UIEdgeInsets(top: 62, left: 0, bottom: 34, right: 0),
        size: CGSize(width: 440, height: variant.largeText ? 2600 : 1300),
        traits: traits
    )
    let localized =
        screen
        .environment(\.locale, Locale(identifier: variant.russian ? "ru" : "en"))
        .environment(\.timeZone, TimeZone(identifier: "UTC") ?? .gmt)
    assertSnapshot(
        of: localized,
        as: .image(perceptualPrecision: 0.98, layout: .device(config: device), traits: traits),
        named: "\(name)-\(variant.name)",
        file: file,
        testName: testName,
        line: line
    )
}
