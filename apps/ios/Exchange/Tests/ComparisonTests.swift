// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import SwiftUI
import Testing
import UIKit

@testable import Stage

struct ComparisonTests {
    @Test
    func theFullFingerprintKeepsEveryRepeatedGroup() {
        let groups = Array(repeating: "00abcdef", count: 15) + ["fedcba00"]
        let code = groups.joined(separator: " ")
        #expect(Fingerprint.groups(code) == groups)
        #expect(Fingerprint.groups(code).joined(separator: " ") == code)
    }

    @MainActor
    @Test
    func theRussianComparisonShowsEveryGroupFromTheNativeOffer() throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let first = try ExchangeTests().create(in: folder, name: "first", language: .russian)
        let second = try ExchangeTests().create(in: folder, name: "second")
        defer {
            first.lock()
            second.lock()
        }
        let offer = try first.offer()
        let code = try first.compare(peer: second.offer())
        #expect(try second.compare(peer: offer) == code)
        #expect(Fingerprint.groups(code).joined(separator: " ") == code)
        let interface = Fingerprint(code: code)
            .environment(\.locale, Locale(identifier: "ru"))
            .padding()
            .frame(width: 390)
            .background(Color(uiColor: .systemBackground))
        let renderer = ImageRenderer(content: interface)
        let image = try #require(renderer.uiImage)
        #expect(image.size.height > 200)
        Attachment.record(try #require(image.pngData()), named: "fingerprint-ru.png")
        let large = ImageRenderer(
            content: interface.environment(\.dynamicTypeSize, .accessibility5)
        )
        let accessible = try #require(large.uiImage)
        #expect(accessible.size.width == image.size.width)
        #expect(accessible.size.height > image.size.height * 2)
        Attachment.record(try #require(accessible.pngData()), named: "fingerprint-ru-large.png")
        let intro = try first.introduce()
        let secondCode = try first.inspect(introduction: second.introduce())
        #expect(try second.inspect(introduction: intro) == secondCode)
        try first.pair()
        try second.pair()
        let request = try second.request()
        try second.handoff(packet: request)
        let review = try first.review(capsule: request)
        #expect(review.contains("Тестовая проверка контакта"))
        #expect(review.contains("Этот тест не разрешает никаких платежей"))
    }

    private func admission(_ action: AdmissionAction, _ code: String? = nil) -> Step {
        .admission(
            AdmissionView(
                role: .device,
                step: "",
                fingerprint: code,
                actions: [action, .retry],
                hasPacket: true,
                decisionVaultChecks: nil,
                deadlineSeconds: nil
            )
        )
    }

    @Test
    func transfersAndRetriesStayNeutralInEveryMode() {
        let trial = QuorumTrial()
        let transfers: [Step] = [
            .offer, .introduction, .quorum(trial, .receive(.card, 0)),
            .quorum(trial, .receive(.introduction, 2)), admission(.readCard), admission(.readSetup),
        ]
        for step in transfers {
            #expect(step.comparisonPhase(busy: false, hasProblem: false) == .transfer)
            #expect(step.comparisonPhase(busy: true, hasProblem: false) == .working)
            #expect(step.comparisonPhase(busy: false, hasProblem: true) == .missing)
        }
        for phase in [ComparisonPhase.ready, .transfer, .working, .missing, .paused, .unavailable] {
            #expect(phase.disc == 0)
        }
    }

    @Test
    func onlyAVisibleCodeHighlightsItsHalf() {
        let trial = QuorumTrial()
        let checks: [(Step, ComparisonPhase)] = [
            (.firstCode("00abcdef"), .first), (.secondCode("fedcba00"), .second),
            (.quorum(trial, .compare(.card, "00abcdef")), .first),
            (.quorum(trial, .compare(.introduction, "fedcba00")), .second),
            (admission(.confirmPeer, "00abcdef"), .first),
            (admission(.confirmLink, "fedcba00"), .second),
        ]
        for (step, phase) in checks {
            #expect(step.comparisonPhase(busy: false, hasProblem: false) == phase)
            #expect(step.comparisonPhase(busy: true, hasProblem: false) == .working)
            #expect(step.comparisonPhase(busy: false, hasProblem: true) == .paused)
        }
        #expect(ComparisonPhase.first.disc == 1)
        #expect(ComparisonPhase.second.disc == 2)
        for step in [
            Step.firstCode(""), .quorum(trial, .compare(.introduction, " ")),
            admission(.confirmLink),
        ] {
            #expect(step.comparisonPhase(busy: false, hasProblem: false) == .unavailable)
        }
    }

    @Test
    func closedSessionsAndResultsDoNotShowAComparison() {
        #expect(Step.idle.comparisonPhase(busy: false, hasProblem: false) == .ready)
        #expect(Step.idle.comparisonPhase(busy: true, hasProblem: false) == .working)
        #expect(Step.idle.comparisonPhase(busy: false, hasProblem: true) == nil)
        for step in [
            Step.paired, .waiting(100, updated: false), .sent(false),
            .quorum(QuorumTrial(), .applied), admission(.verify),
        ] {
            #expect(step.comparisonPhase(busy: false, hasProblem: false) == nil)
            #expect(step.comparisonPhase(busy: true, hasProblem: false) == nil)
        }
    }

    @MainActor
    @Test
    func theComparisonHeaderFitsRussianLabelsAtCompactWidth() throws {
        let phases: [ComparisonPhase] = [.transfer, .first, .working, .missing, .second]
        let headers = VStack(alignment: .leading, spacing: 16) {
            ForEach(phases, id: \.self) { phase in
                ComparisonHeader(phase: phase, progress: nil)
            }
        }
        .padding()
        .frame(width: 360)
        .environment(\.locale, Locale(identifier: "ru"))
        .background(Color(uiColor: .systemBackground))
        let host = UIHostingController(rootView: headers)
        let size = host.sizeThatFits(
            in: CGSize(width: 360, height: CGFloat.greatestFiniteMagnitude)
        )
        let scene = try #require(
            UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        )
        let window = UIWindow(windowScene: scene)
        window.frame = CGRect(origin: .zero, size: size)
        host.safeAreaRegions = []
        window.rootViewController = host
        window.isHidden = false
        defer { window.isHidden = true }
        let view = try #require(host.view)
        view.layoutIfNeeded()
        let image = UIGraphicsImageRenderer(size: size).image { _ in
            let rendered = view.drawHierarchy(in: view.bounds, afterScreenUpdates: true)
            #expect(rendered)
        }
        #expect(image.size.height >= 64 * CGFloat(phases.count))
        Attachment.record(try #require(image.pngData()), named: "disc-ru.png")
    }
}
