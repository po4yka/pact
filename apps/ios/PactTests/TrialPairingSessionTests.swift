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
            let one = try await first.startPairing(deviceName: nil, choice: .newContact)
            let two = try await second.joinPairing(
                deviceName: "Anna’s phone",
                choice: .newContact,
                packet: transfer(one.packet, .offer, from: first, to: second)
            )
            let review = try await first.receivePairing(
                transfer(two.packet, .offer, from: second, to: first)
            )
            #expect(review.peerName == "Anna’s phone" && !review.peerVerified)
            let three = try await first.confirmPairing(reason: "")
            let answer = try await second.receivePairing(
                transfer(three.packet, .confirmation, from: first, to: second)
            )
            #expect(answer.peerName == "Phone A" && answer.peerVerified)
            let four = try await second.confirmPairing(reason: "")
            let finish = try await first.receivePairing(
                transfer(four.packet, .confirmation, from: second, to: first)
            )
            #expect(finish.stage == .finish)
            #expect(!(await first.hasContact()))
            let five = try await first.confirmPairing(reason: "")
            #expect(await first.hasContact())
            #expect(!(await second.hasContact()))
            let added = try await second.receivePairing(
                transfer(five.packet, .confirmation, from: first, to: second)
            )
            #expect(added.stage == .complete && added.packet.isEmpty)
            #expect(await second.hasContact())
        }

        @Test func aWrongFirstCodeIsRejected() async throws {
            await #expect(throws: PairingFailure.rejected) {
                _ = try await first.joinPairing(
                    deviceName: nil,
                    choice: .newContact,
                    packet: Data("not a code".utf8)
                )
            }
        }

        /// A cancelled prompt closes the exchange of the core. A saved session reopens its journal,
        /// so the same step stays.
        @Test func aCancelledPromptKeepsTheStepOfASavedSession() async throws {
            let signer = PromptFreeTrialSigner(cancelAt: 1)
            let saved = TrialRequestSession(
                signer: signer,
                deviceName: "Phone A",
                persistent: true,
                engine: try await TrialEngines.persistent(
                    signer: signer,
                    journal: UITestJournal(),
                    authorizationPrompts: 2
                )
            )
            let one = try await saved.startPairing(deviceName: nil, choice: .newContact)
            let two = try await second.joinPairing(
                deviceName: nil,
                choice: .newContact,
                packet: one.packet
            )
            await #expect(throws: PairingFailure.rejected) {
                _ = try await saved.receivePairing(Data("not a code".utf8))
            }
            #expect(try await saved.currentPairing() == one)
            let review = try await saved.receivePairing(two.packet)
            await #expect(throws: PairingFailure.cancelled) {
                _ = try await saved.confirmPairing(reason: "")
            }
            #expect(try await saved.currentPairing() == review)
        }

        @Test func aReaderOfTheOfferIgnoresAConfirmationPart() async throws {
            let one = try await first.startPairing(deviceName: nil, choice: .newContact)
            let parts = try first.qrParts(.confirmation, bytes: one.packet)
            let reader = try second.qrReader(.offer)
            #expect(try reader.receive(parts.next()) == nil)
            #expect(try reader.progress().read == 0)
        }
    }
#endif
