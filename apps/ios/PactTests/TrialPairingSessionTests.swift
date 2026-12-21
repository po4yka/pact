// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import PactRequests
    import Testing

    @testable import Pact

    /// The pairing calls of the trial session with the Rust core: two
    /// sessions exchange each message through the QR parts and readers, as
    /// two phones do through the screen and the camera.
    @Suite(.enabled(if: TrialEngines.isCompiled))
    struct TrialPairingSessionTests {
        let first = TrialRequestSession(signer: PromptFreeTrialSigner(), deviceName: "Phone A")
        let second = TrialRequestSession(signer: PromptFreeTrialSigner(), deviceName: "Phone B")

        /// Sends `bytes` through the QR parts and a reader of `message`.
        private func transfer(
            _ bytes: Data,
            _ message: PairingMessage,
            from sender: TrialRequestSession,
            to receiver: TrialRequestSession
        ) throws -> Data {
            let parts = try sender.qrParts(message, bytes: bytes)
            let reader = try receiver.qrReader(message)
            for _ in 0..<200 {
                _ = try reader.receive(parts.next())
                if let received = try reader.message() { return received }
            }
            throw PairingFailure.failure
        }

        @Test func twoSessionsPairThroughTheQrTransport() async throws {
            let offerA = try await first.offer(deviceName: nil)
            let offerB = try await second.offer(deviceName: "Anna’s phone")
            let codeA = try await first.compare(
                peer: transfer(offerB, .offer, from: second, to: first)
            )
            let codeB = try await second.compare(
                peer: transfer(offerA, .offer, from: first, to: second)
            )
            #expect(codeA.groups == codeB.groups)
            #expect(codeA.position == 1 && codeA.total == 2)
            #expect(codeA.deviceName == "Anna’s phone")
            #expect(codeB.deviceName == "Phone A")

            let introA = try await first.introduce()
            let introB = try await second.introduce()
            let secondA = try await first.inspect(
                introduction: transfer(introB, .introduction, from: second, to: first)
            )
            let secondB = try await second.inspect(
                introduction: transfer(introA, .introduction, from: first, to: second)
            )
            #expect(secondA.groups == secondB.groups)
            #expect(secondA.position == 2)

            #expect(!(await first.hasContact()))
            try await first.pair()
            #expect(await first.hasContact())
            #expect(!(await second.hasContact()))
        }

        @Test func aWrongOfferIsRejectedAndEndsTheEngine() async throws {
            _ = try await first.offer(deviceName: nil)
            await #expect(throws: PairingFailure.rejected) {
                _ = try await first.compare(peer: Data("not an offer".utf8))
            }
            await #expect(throws: PairingFailure.failure) { try await first.pair() }
        }

        @Test func aReaderOfTheOfferIgnoresAnIntroductionPart() async throws {
            let offer = try await first.offer(deviceName: nil)
            let parts = try first.qrParts(.introduction, bytes: offer)
            let reader = try second.qrReader(.offer)
            #expect(try reader.receive(parts.next()) == nil)
            #expect(try reader.progress().read == 0)
        }
    }
#endif
