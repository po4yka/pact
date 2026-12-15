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
        let intro = try first.introduce()
        let secondCode = try first.inspect(introduction: second.introduce())
        #expect(try second.inspect(introduction: intro) == secondCode)
        try first.pair()
        try second.pair()
        let request = try second.request()
        try second.handoff(packet: request)
        let review = try first.review(capsule: request)
        #expect(review.contains("Тестовая проверка контакта"))
        #expect(review.contains("Платежи не разрешаются"))
    }

    @Test
    func eachDiscHalfStaysVisibleDuringTransferAndComparisonOnly() {
        #expect(Step.idle.comparisonPhase == 0)
        #expect(Step.offer.comparisonPhase == 1)
        #expect(Step.firstCode("00abcdef").comparisonPhase == 1)
        #expect(Step.introduction.comparisonPhase == 2)
        #expect(Step.secondCode("fedcba00").comparisonPhase == 2)
        #expect(Step.paired.comparisonPhase == nil)
    }
}
