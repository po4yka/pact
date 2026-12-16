// SPDX-License-Identifier: MPL-2.0

import SnapshotTesting
import SwiftUI
import Testing
import UIKit

@testable import PactDesign

/// Snapshot tests of the shared components (docs/PLATFORM-STACK.md §4.9).
/// Each sample screen is recorded in the light and dark appearances and with
/// an accessibility text size, on the screen of an iPhone.
///
/// The recorded images are in `__Snapshots__/ComponentSnapshotTests/`. They
/// are correct only on the simulator of CI: `PACT_IOS_DESTINATION` in
/// `.github/workflows/ios.yml`, an iPhone 18 Pro Max with iOS 27.2.
/// `apps/ios/README.md` tells how to record the images again after an
/// intended change of the UI.
///
/// The screens use the trust states of `TrustStatePresentation` and the
/// sample data of `PreviewSamples.swift`. The images have the height of the
/// screen. At the text size AX2, the last fact of the fact list is below the
/// image, so a separate snapshot covers a status view with a detail line.
@Suite struct ComponentSnapshotTests {
    @Test func acceptedPartsCountOnce() {
        let progress = ScanProgress(accepted: Set([-1, 0, 0, 2, 4]), total: 4)
        #expect(progress.count == 2)
        #expect(ScanProgress(accepted: [1], total: nil).count == 0)
        #expect(ScanProgress(accepted: [0], total: -1).count == 0)
        let samples = VStack(spacing: 20) {
            HStack {
                ForEach(0...2, id: \.self) { stage in
                    SplitDisc(stage: stage).frame(width: 96, height: 96)
                }
            }
            progress
        }
        .padding()
        .frame(width: 360)
        assertSnapshot(of: samples, as: .image(layout: .sizeThatFits))
    }

    @Test(arguments: SnapshotVariant.allCases)
    func theStatusViewsAgreeWithTheirRecordedSnapshot(variant: SnapshotVariant) {
        let screen = NavigationStack {
            List {
                ForEach(TrustStatePresentation.allCases, id: \.self) { state in
                    StatusView(state.content)
                }
            }
            .navigationTitle("Trust states")
        }

        assertSnapshot(of: screen, as: variant.strategy(), named: variant.rawValue)
    }

    @Test(arguments: SnapshotVariant.allCases)
    func theContactHeaderAndTheTermsAgreeWithTheirRecordedSnapshot(variant: SnapshotVariant) {
        let screen = NavigationStack {
            List {
                Section {
                    TermsRow("Amount", value: "500.00 GEL", style: .amount)
                    TermsRow("Payee", value: "Boris Ivanov", style: .payee)
                    TermsRow(
                        "Account",
                        value: "GE29 NB00 0000 0101 9049 17",
                        style: .tabularFigures
                    )
                    TermsRow("Purpose", value: "Rent for December, the flat on the second floor")
                } header: {
                    ContactHeader(
                        localName: "Boris",
                        deviceName: "iPhone of Boris",
                        status: TrustStatePresentation.verified.content
                    )
                }
            }
            .navigationTitle("Request")
        }

        assertSnapshot(of: screen, as: variant.strategy(), named: variant.rawValue)
    }

    @Test(arguments: SnapshotVariant.allCases)
    func theFactListAgreesWithItsRecordedSnapshot(variant: SnapshotVariant) {
        let screen = NavigationStack {
            List {
                FactList(facts: sampleResultFacts)
            }
            .navigationTitle("Result")
        }

        assertSnapshot(of: screen, as: variant.strategy(), named: variant.rawValue)
    }

    @Test(arguments: SnapshotVariant.allCases)
    func aStatusViewWithADetailLineAgreesWithItsRecordedSnapshot(variant: SnapshotVariant) throws {
        let fact = try #require(sampleResultFacts.last { $0.detail != nil })
        let screen = NavigationStack {
            List {
                StatusView(fact)
            }
            .navigationTitle("Detail line")
        }

        assertSnapshot(of: screen, as: variant.strategy(), named: variant.rawValue)
    }
}

/// One appearance and text size of a snapshot. It is the same as in the
/// snapshot tests of `PactAbout`.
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
