// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import Testing

    @testable import PactCoreFFI

    extension JournalTests {
        enum PendingAction { case none, cancel, accept }

        @Test(arguments: [PendingAction.none, .cancel, .accept])
        func rotateReceiveKeyAndUseBothRoutesAfterRestart(action: PendingAction) async throws {
            let a = try await open(true)
            let b = try await open(false)
            let id = try await pair(a, b)
            if action == .none {
                try await rotate(a, b, id)
            } else {
                let packet = try await a.requestDeferred(nil)
                let review = try await b.review(capsule: packet)
                let reply = try await b.decide(review.operationID, decision: .approve)
                _ = try await a.portable(.rotateDevice(emergency: false), deviceName: "A")
                try await rotate(a, b, id)
                let resumed = try await open(true)
                try await finish(action, resumed, id, reply)
                resumed.lock()
            }
            let resumed = try await open(true)
            for engine in [resumed, b] {
                let ready = try await engine.perform(.select(id))
                #expect(ready.selected?.contact.id == id)
                #expect(ready.pausedRelationship == nil)
                #expect(ready.selected?.pending == false)
            }
            let packet = try await b.requestContactCheck()
            let review = try await resumed.review(capsule: packet)
            let reply = try await resumed.decide(review.operationID, decision: .approve)
            let outcome = try await b.accept(reply: reply)
            #expect(outcome.decision == .approve)
        }

        private func rotate(_ a: any SavedTrialEngine, _ b: any SavedTrialEngine, _ id: Data)
            async throws
        {
            let initial = try await a.portable(.startRotation(id), deviceName: "A")
            guard case .rotation(let offer) = initial else {
                Issue.record("Expected an offer"); return
            }
            #expect(offer.phase == .offer)
            a.lock()
            let resumed = try await open(true)
            let saved = try await resumed.portable(.rotation(id), deviceName: "A")
            guard case .rotation(let step) = saved else { Issue.record("Lost the offer"); return }
            #expect(step.packet == offer.packet)
            let waiting = try await resumed.perform(.select(id))
            #expect(waiting.selected == nil)
            #expect(waiting.pausedRelationship == id)
            let answer = try await b.portable(.advanceRotation(id, step.packet), deviceName: "B")
            guard case .rotation(let challenge) = answer else {
                Issue.record("Expected a challenge"); return
            }
            #expect(challenge.phase == .challenge)
            let pending = try await b.perform(.select(id))
            #expect(pending.selected == nil)
            #expect(pending.pausedRelationship == id)
            let verified = try await resumed.portable(
                .advanceRotation(id, challenge.packet),
                deviceName: "A"
            )
            guard case .rotation(let proof) = verified else {
                Issue.record("Expected a proof"); return
            }
            #expect(proof.phase == .proof)
            let result = try await b.portable(.advanceRotation(id, proof.packet), deviceName: "B")
            guard case .rotation(let change) = result else {
                Issue.record("Expected completion"); return
            }
            #expect(change.phase == .complete)
            #expect(change.packet.isEmpty)
            resumed.lock()
        }

        private func finish(
            _ action: PendingAction,
            _ resumed: any SavedTrialEngine,
            _ id: Data,
            _ reply: Data
        ) async throws {
            let selected = try await resumed.perform(.select(id))
            let contact = try #require(selected.selected)
            #expect(contact.pending)
            #expect(contact.outgoing == nil)
            if action == .cancel {
                let cancelled = try await resumed.perform(.cancel)
                #expect(cancelled.records.first?.status == .cancelled)
            } else {
                let result = try await resumed.accept(reply: reply)
                #expect(result.decision == .approve)
            }
        }

        @Test func emergencyKeyChangePausesAllContactsAcrossRestart() async throws {
            let a = try await open(true)
            let b = try await open(false)
            let id = try await pair(a, b)
            let start = try await a.portable(.rotateDevice(emergency: true), deviceName: "A")
            guard case .deviceKeys(let keys) = start else {
                Issue.record("Missing key state"); return
            }
            #expect(keys.generation == 2)
            #expect(keys.pending == [id])
            #expect(!keys.overlap)
            a.lock()
            let restarted = try await open(true)
            #expect(try await restarted.perform(.select(id)).pausedRelationship == id)
            let saved = try await restarted.portable(.deviceKeys, deviceName: "A")
            guard case .deviceKeys(let state) = saved else {
                Issue.record("Missing saved keys"); return
            }
            #expect(state.pending == keys.pending)
        }
    }
#endif
