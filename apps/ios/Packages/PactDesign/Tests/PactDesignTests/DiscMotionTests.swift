// SPDX-License-Identifier: MPL-2.0

import SnapshotTesting
import SwiftUI
import Testing
import UIKit

@testable import PactDesign

@Suite struct DiscMotionTests {
    @Test func movementStaysInsideTheDrawingAreaAndLeavesTheCutOpen() {
        for step in -1...61 {
            let fraction = CGFloat(step) / 60
            let upper = DiscPose(upper: true, separation: fraction)
            let lower = DiscPose(upper: false, separation: fraction)
            #expect(upper.x == -lower.x)
            #expect(upper.y == -lower.y)
            #expect(upper.degrees == -lower.degrees)
            #expect((0...0.068).contains(lower.x))
            #expect((0...0.078).contains(lower.y))
            #expect((0...2.6).contains(lower.degrees))
            let radians = CGFloat(lower.degrees) * .pi / 180
            let rotation = sin(radians) * 0.35
            #expect(rotation + lower.y < 0.1)
            #expect(rotation <= lower.y)
        }
    }

    @Test func travelStopsAtBothEnds() {
        for upper in [true, false] {
            let start = DiscPose(upper: upper, separation: -1)
            let end = DiscPose(upper: upper, separation: 2)
            #expect(start.x == 0 && start.y == 0 && start.degrees == 0)
            #expect(abs(end.x) == 0.068)
            #expect(abs(end.y) == 0.078)
            #expect(abs(end.degrees) == 2.6)
        }
    }

    @Test func onlyTheActiveComparisonChangesTheBalance() {
        for stage in [-1, 0, 1, 2, 3] {
            let left = DiscPose.opacity(stage: stage, side: 1)
            let right = DiscPose.opacity(stage: stage, side: 2)
            #expect(left == (stage == 2 ? 0.52 : 1))
            #expect(right == (stage == 1 ? 0.52 : 1))
        }
    }

    @Test func compactAndLargeDiscsKeepTheirSlotsAtIntermediatePositions() {
        let samples = VStack(spacing: 12) {
            ForEach([CGFloat(1), 0.72, 0.34, 0], id: \.self) { position in
                HStack(spacing: 12) {
                    SplitDisc(stage: 0).frame(width: 52, height: 52)
                    SplitDisc(stage: 1).frame(width: 64, height: 64)
                    SplitDisc(stage: 0, separation: position).frame(width: 104, height: 104)
                    SplitDisc(stage: 2).frame(width: 68, height: 68)
                }
            }
        }
        .padding()
        .background(.white)
        .environment(\.colorScheme, .light)
        let traits = UITraitCollection { $0.accessibilityContrast = .high }
        assertSnapshot(of: samples, as: .image(layout: .sizeThatFits, traits: traits))
    }
}
