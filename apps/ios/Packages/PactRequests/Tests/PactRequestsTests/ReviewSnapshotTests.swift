// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SnapshotTesting
import SwiftUI
import Testing

@testable import PactRequests

/// Snapshot tests of the review and the confirmation sheet. The images are
/// correct only on the simulator of CI (see `apps/ios/README.md`).
@MainActor
@Suite struct ReviewSnapshotTests {
    private func screen(_ review: ApprovalReview) -> some View {
        NavigationStack {
            ReviewContent(review: review, now: snapshotNow, onApprove: {}, onDecline: {})
        }
    }

    @Test(arguments: SnapshotVariant.all)
    func theFirstApprovalOfAClaim(variant: SnapshotVariant) {
        assertScreen(screen(sampleReview()), variant, named: "claim-first")
    }

    @Test(arguments: SnapshotVariant.all)
    func aTrialContactCheck(variant: SnapshotVariant) {
        let fingerprint = "01234567 89abcdef 12345678 9abcdef0 23456789 abcdef01 3456789a bcdef012"
        let review = sampleReview(
            terms: .contactCheck,
            requester: fingerprint,
            device: "Boris",
            fingerprint: fingerprint
        )
        assertScreen(screen(review), variant, named: "trial-contact")
    }

    @Test(arguments: SnapshotVariant.appearances)
    func theLaterApprovalOfAClaim(variant: SnapshotVariant) {
        assertScreen(
            screen(sampleReview(firstApprovalCommitted: true)),
            variant,
            named: "claim-later"
        )
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func aContactCheck(variant: SnapshotVariant) {
        assertScreen(
            screen(sampleReview(terms: .contactCheck, firstApprovalCommitted: true)),
            variant,
            named: "contact-check"
        )
    }

    @Test(arguments: SnapshotVariant.all)
    func anUnverifiedRequesterOnAnUnknownDevice(variant: SnapshotVariant) {
        let review = sampleReview(
            requester: "Anna",
            device: variant.russian ? "Неизвестное устройство" : "Unknown device",
            trust: .unverified
        )
        assertScreen(screen(review), variant, named: "unverified")
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func twoAuthorizationPrompts(variant: SnapshotVariant) {
        assertScreen(screen(sampleReview(prompts: 2)), variant, named: "two-prompts")
    }

    @Test(arguments: SnapshotVariant.appearances + [.largeText, .russianLight])
    func keyDataThatIsNotCurrent(variant: SnapshotVariant) {
        assertScreen(
            screen(sampleReview(trust: .stale, keyDataCurrent: false)),
            variant,
            named: "key-data"
        )
    }

    @Test(arguments: SnapshotVariant.all)
    func aDeferredRequest(variant: SnapshotVariant) {
        assertScreen(
            screen(sampleReview(freshness: .deferred, expiresIn: 3 * 86_400 + 5 * 3600)),
            variant,
            named: "deferred"
        )
    }

    @Test(arguments: SnapshotVariant.appearances)
    func aDeclineOnlyReview(variant: SnapshotVariant) {
        assertScreen(
            screen(sampleReview(expiresIn: 30, decisions: [.decline])),
            variant,
            named: "decline-only"
        )
    }

    /// The light navigation bar uses different glyphs on the iOS 27.0 simulator.
    private func confirmationName(_ name: String, _ variant: SnapshotVariant) -> String {
        guard #available(iOS 27.0, *), !variant.dark else { return name }
        if #unavailable(iOS 27.1) {
            return "\(name)-ios27_0"
        }
        return name
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func theProtectedConfirmation(variant: SnapshotVariant) {
        let sheet = ApprovalConfirmationContent(
            review: sampleReview(prompts: 2),
            inputProtection: .seconds(3600),
            now: snapshotNow,
            onApprove: {},
            onCancel: {}
        )
        assertScreen(sheet, variant, named: confirmationName("confirm-protected", variant))
    }

    @Test(arguments: SnapshotVariant.appearances + [.russianLight])
    func theEnabledConfirmation(variant: SnapshotVariant) {
        let sheet = ApprovalConfirmationContent(
            review: sampleReview(terms: .contactCheck),
            inputProtection: .zero,
            onApprove: {},
            onCancel: {}
        )
        assertScreen(sheet, variant, named: confirmationName("confirm-enabled", variant))
    }
}
