// SPDX-License-Identifier: MPL-2.0

import SnapshotTesting
import SwiftUI
import Testing
import UIKit

@testable import PactDesign

@Suite struct DiscMotionTests {
    @Test func movementStaysInsideTheDrawingAreaAndLeavesTheCutOpen() {
        let bounds = CGRect(x: -1, y: -1, width: 102, height: 102)
        let left = DiscGeometry.left
        let right = DiscGeometry.right
        for step in -1...61 {
            let pose = DiscPose(separation: CGFloat(step) / 60)
            let shiftedLeft = left.offsetBy(dx: -pose.offset, dy: 0)
            let shiftedRight = right.offsetBy(dx: pose.offset, dy: 0)
            #expect(bounds.contains(shiftedLeft.boundingRect))
            #expect(bounds.contains(shiftedRight.boundingRect))
            #expect(shiftedLeft.boundingRect.midY == left.boundingRect.midY)
            #expect(shiftedRight.boundingRect.midY == right.boundingRect.midY)
            #expect(shiftedLeft.intersection(shiftedRight).cgPath.isEmpty)
            #expect(pose.offset >= 0)
            #expect(pose.engravingOffset >= pose.offset)
        }
    }

    @Test func engravingSettlesAfterTheHalves() {
        let nearRest = DiscPose(separation: 0.1)
        #expect(nearRest.offset == 0)
        #expect(nearRest.engravingOffset > 0)
        let rest = DiscPose(separation: 0)
        #expect(rest.offset == 0)
        #expect(rest.engravingOffset == 0)
    }

    @Test(arguments: [false, true])
    func onlyTheActiveComparisonChangesTheBalance(increased: Bool) {
        for stage in [-1, 0, 1, 2, 3] {
            let left = DiscPose.opacity(stage: stage, side: 1, increased: increased)
            let right = DiscPose.opacity(stage: stage, side: 2, increased: increased)
            #expect((left > right) == (stage == 1))
            #expect((left < right) == (stage == 2))
            #expect(max(left, right) == 1)
        }
    }

    @Test func compactAndLargeDiscsKeepTheirSlotsAtIntermediatePositions() {
        let samples = VStack(spacing: 12) {
            ForEach([CGFloat(0.72), 0.4, 0.1, 0], id: \.self) { position in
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
