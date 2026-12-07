// SPDX-License-Identifier: MPL-2.0

import ExchangeBindings
import Foundation
import Testing

extension ExchangeTests {
    @Test(arguments: [true, false], [true, false])
    func fourDevicesEnforceScopeAndCircle(identity: Bool, common: Bool) throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let collector = try create(in: folder, name: "collector")
        let voter = try create(in: folder, name: "voter")
        let relay = try create(in: folder, name: "relay")
        let reader = try create(in: folder, name: "reader")
        let devices = [collector, voter, relay, reader]
        defer { for device in devices { device.lock() } }
        let roles: [QuorumRole] = [.collector, .voter, .relay, .reader]
        let cards = try zip(devices, roles).map { device, role in
            try device.quorumStart(
                role: role,
                scope: identity ? .identity : .relationship,
                commonCircle: common
            )
        }
        let first = try compare(devices, cards) { try $0.quorumCard(packet: $1) }
        let intros = try devices.map { try $0.quorumIntroduce() }
        let second = try compare(devices, intros) { try $0.quorumIntro(packet: $1) }
        #expect(first != second)
        let reviews = try devices.map { try $0.quorumConfirm() }
        let review = try #require(reviews.first)
        #expect(reviews.allSatisfy { $0 == review })
        #expect(review.contains("Remove test approval permission from Voter"))
        #expect(
            review.contains(identity ? "the test identity" : "only the relationship with Relay")
        )

        #expect(try collector.quorumVote() == nil)
        let vote = try #require(try voter.quorumVote())
        try voter.quorumHandoff(packet: vote)
        #expect(try collector.quorumCollect(packet: vote) == .applied)
        let toVoter = try transfer(collector, to: voter, role: .voter)
        let toRelay = try transfer(collector, to: relay, role: .relay)
        #expect(toVoter != toRelay)
        if identity && common {
            let toReader = try transfer(relay, to: reader, role: .reader)
            #expect(toReader != toRelay)
        } else {
            #expect(throws: ExchangeError.Rejected) { try relay.quorumSend(destination: .reader) }
        }
    }

    private func compare(
        _ devices: [Exchange],
        _ packets: [Data],
        receive: (Exchange, Data) throws -> String?
    ) throws -> String {
        var codes: [String] = []
        for (index, device) in devices.enumerated() {
            let others = packets.indices.filter { $0 != index }
            for peer in others.dropLast() {
                #expect(try receive(device, packets[peer]) == nil)
            }
            let last = try #require(others.last)
            codes.append(try #require(try receive(device, packets[last])))
        }
        let first = try #require(codes.first)
        #expect(!first.isEmpty && codes.allSatisfy { $0 == first })
        return first
    }

    private func transfer(_ from: Exchange, to: Exchange, role: QuorumRole) throws -> Data {
        let packet = try from.quorumSend(destination: role)
        try from.quorumHandoff(packet: packet)
        #expect(try to.quorumApply(packet: packet) == .applied)
        let redelivery = try from.quorumSend(destination: role)
        #expect(redelivery == packet)
        try from.quorumHandoff(packet: redelivery)
        #expect(try to.quorumApply(packet: redelivery) == .duplicate)
        return packet
    }
}
