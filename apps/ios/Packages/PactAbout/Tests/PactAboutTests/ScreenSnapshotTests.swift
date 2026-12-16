// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SnapshotTesting
import SwiftUI
import Testing
import UIKit

@testable import PactAbout

/// Snapshot tests of the About and Profile screens (docs/PLATFORM-STACK.md
/// §4.9). Each screen is recorded in the light and dark appearances and with
/// an accessibility text size, on the screen of an iPhone.
///
/// The recorded images are in `__Snapshots__/ScreenSnapshotTests/`. They are
/// correct only on the simulator of CI: `PACT_IOS_DESTINATION` in
/// `.github/workflows/ios.yml`, an iPhone 18 Pro Max with iOS 27.2. A different
/// simulator renders text and system controls differently. `apps/ios/README.md`
/// tells how to run the tests on that simulator and how to record the images
/// again after an intended change of the UI.
///
@Suite struct ScreenSnapshotTests {
    @Test(arguments: SnapshotVariant.allCases)
    func theAboutScreenAgreesWithItsRecordedSnapshot(variant: SnapshotVariant) {
        let screen = NavigationStack {
            AboutContent(
                state: .loaded(sampleCoreInfo),
                onOpenProfile: { _ in },
                onRetry: {}
            )
            .navigationTitle("About Pact")
        }

        assertSnapshot(of: screen, as: variant.strategy(), named: variant.rawValue)
    }

    @Test func theWideLayoutShowsTheSelectedProfileAndItsDetails() {
        let profile = sampleCoreInfo.profiles[2]
        let screen = AboutSplitView {
            AboutContent(
                state: .loaded(sampleCoreInfo),
                selection: profile.id,
                onOpenProfile: { _ in },
                onRetry: {}
            )
            .navigationTitle("About Pact")
        } detail: {
            ProfileContent(state: .loaded(profile))
                .navigationTitle(Text(verbatim: profile.id.rawValue))
        }
        let traits = UITraitCollection { traits in
            traits.userInterfaceIdiom = .pad
            traits.displayScale = 2
            traits.horizontalSizeClass = .regular
            traits.verticalSizeClass = .regular
            traits.userInterfaceStyle = .light
            traits.preferredContentSizeCategory = .large
        }
        let tablet = ViewImageConfig(
            safeArea: UIEdgeInsets(top: 24, left: 0, bottom: 20, right: 0),
            size: CGSize(width: 1194, height: 834),
            traits: traits
        )
        assertSnapshot(
            of: screen,
            as: .image(perceptualPrecision: 0.98, layout: .device(config: tablet), traits: traits)
        )
    }

    @Test(arguments: SnapshotVariant.allCases)
    func theProfileScreenAgreesWithItsRecordedSnapshot(variant: SnapshotVariant) {
        let profile = sampleCoreInfo.profiles[0]
        let screen = NavigationStack {
            ProfileContent(state: .loaded(profile))
                .navigationTitle(Text(verbatim: profile.id.rawValue))
        }

        assertSnapshot(of: screen, as: variant.strategy(), named: variant.rawValue)
    }
}

/// One appearance and text size of a snapshot.
enum SnapshotVariant: String, CaseIterable, Sendable {
    case light
    case dark
    /// The accessibility text size AX2 (`accessibilityLarge`). Its body text
    /// is about two times the default size, near the font scale 2 of the
    /// Android screenshots.
    case largeText

    /// The image strategy of the variant on the pinned iPhone screen.
    func strategy<Screen: View>() -> Snapshotting<Screen, UIImage> {
        let traits = UITraitCollection { traits in
            traits.userInterfaceIdiom = .phone
            traits.displayScale = 3
            traits.horizontalSizeClass = .compact
            traits.verticalSizeClass = .regular
            traits.userInterfaceStyle = self == .dark ? .dark : .light
            traits.preferredContentSizeCategory =
                self == .largeText ? .accessibilityLarge : .large
        }
        let iPhone = ViewImageConfig(
            safeArea: UIEdgeInsets(top: 62, left: 0, bottom: 34, right: 0),
            size: CGSize(width: 440, height: 956),
            traits: traits
        )
        return .image(perceptualPrecision: 0.98, layout: .device(config: iPhone), traits: traits)
    }
}

@Suite struct AboutDiscTests {
    @Test func onlyHorizontalDragsMoveTheHalvesAndStopAtFullSeparation() {
        #expect(AboutDisc.separation(for: CGSize(width: 8, height: 40)) == nil)
        #expect(AboutDisc.separation(for: CGSize(width: 28, height: 8)) == 0.5)
        #expect(AboutDisc.separation(for: CGSize(width: -28, height: 8)) == 0.5)
        #expect(AboutDisc.separation(for: CGSize(width: 240, height: 0)) == 1)
    }

    @Test func theReleaseContinuesTheSpeedOfTheFinger() {
        let inward = AboutDisc.releaseVelocity(
            translation: CGSize(width: 28, height: 0),
            velocity: CGSize(width: -112, height: 0),
            separation: 0.5
        )
        #expect(inward == 4)
        let mirrored = AboutDisc.releaseVelocity(
            translation: CGSize(width: -28, height: 0),
            velocity: CGSize(width: 112, height: 0),
            separation: 0.5
        )
        #expect(mirrored == 4)
        let outward = AboutDisc.releaseVelocity(
            translation: CGSize(width: 28, height: 0),
            velocity: CGSize(width: 112, height: 0),
            separation: 0.5
        )
        #expect(outward == -4)
    }

    @Test func aReleaseWithoutHorizontalTravelStartsFromRest() {
        let beyondTravel = AboutDisc.releaseVelocity(
            translation: CGSize(width: 90, height: 0),
            velocity: CGSize(width: 400, height: 0),
            separation: 1
        )
        #expect(beyondTravel == 0)
        let atRest = AboutDisc.releaseVelocity(
            translation: CGSize(width: 0.2, height: 0),
            velocity: CGSize(width: -9000, height: 0),
            separation: 0
        )
        #expect(atRest == 0)
        let flick = AboutDisc.releaseVelocity(
            translation: CGSize(width: 2, height: 0),
            velocity: CGSize(width: -9000, height: 0),
            separation: 0.04
        )
        #expect(flick == 750)
    }

    @Test func theRussianExplanationFitsANarrowColumn() {
        let screen = AboutDisc()
            .frame(width: 280)
            .padding()
            .background(.white)
            .environment(\.colorScheme, .light)
            .environment(\.locale, Locale(identifier: "ru"))
            .dynamicTypeSize(.large)
        assertSnapshot(of: screen, as: .image(layout: .sizeThatFits))
    }
}
