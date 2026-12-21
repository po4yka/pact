// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import SwiftUI
    import Testing

    @testable import PactCoreFFI
    @testable import PactRequests

    @MainActor
    @Suite struct RemoteStepsTests {
        private let own =
            "pact-check1:" + Array(repeating: "12345678", count: 16).joined(separator: " ")

        @Test func rejectWrongStepOwnAndOversizedReplacement() {
            let peer = own.replacingOccurrences(of: "12345678", with: "abcdef12")
            var input = RemoteCodeInput()
            input.replace(peer, own: own, first: true)
            #expect(input.error == nil)
            #expect(input.text == peer)
            for invalid in [
                String(repeating: "a", count: 257), own, String(peer.dropLast()), peer.uppercased(),
                peer + " ", peer.replacingOccurrences(of: "check1", with: "check2"),
            ] {
                input.replace(invalid, own: own, first: true)
                #expect(input.error != nil)
                #expect(input.text != peer)
            }
            let second = peer.replacingOccurrences(of: "check1", with: "check2")
            input.replace(
                second,
                own: own.replacingOccurrences(of: "check1", with: "check2"),
                first: false
            )
            #expect(input.error == nil)
        }

        @Test func previousFilesRetainTheirPurpose() {
            #expect(RemoteStep.first.filename == RemoteStep.reply.filename)
            #expect(RemoteStep.second.filename == RemoteStep.introduction.filename)
            #expect(RemoteStep.saved.filename == RemoteStep.receipt.filename)
            #expect(RemoteStep.reply.incoming == nil)
            #expect(RemoteStep.receipt.incoming != nil)
            #expect(RemoteStep("unexpected").incoming == nil)
        }

        @Test func theInputEndsWithItsStep() {
            let editor = RemoteEditor()
            editor.show(progress("first"))
            editor.check.input.replace("pact-check1:abcdef12", own: own, first: true)
            editor.check.verified = true

            editor.changePlan()
            #expect(editor.step == .plan)
            #expect(editor.check.input.text.isEmpty)
            #expect(!editor.check.verified)
            #expect(editor.plan.delivery == .signal)
            #expect(editor.plan.check == .telegram)

            editor.check.input.replace("pact-check1:abcdef12", own: own, first: true)
            editor.check.verified = true
            editor.show(progress("introduction"))
            #expect(editor.step == .introduction)
            #expect(editor.check.input.text.isEmpty)
            #expect(!editor.check.verified)
        }

        @Test func theExchangeResumesOneTimeForOnePresentation() {
            let editor = RemoteEditor()
            #expect(editor.start())
            #expect(!editor.start())
        }

        private func progress(_ stage: String) -> RemoteProgress {
            RemoteProgress(
                stage: stage,
                delivery: "Signal",
                verification: "Telegram",
                witnesses: [],
                peer: "",
                packet: Data(),
                reference: Data(),
                code: own,
                method: "",
                expires: .distantPast
            )
        }

        @Test(arguments: [SnapshotVariant.light, .russianLight, .russianLargeText])
        func verification(_ variant: SnapshotVariant) {
            assertScreen(
                List {
                    RemoteCheck(
                        first: true,
                        own: own,
                        chat: .signal,
                        peer: "",
                        draft: .constant(RemoteCheckDraft())
                    ) { _ in }
                },
                variant,
                named: "remote-check"
            )
        }

        @Test func channels() {
            assertScreen(
                List {
                    RemotePlan(
                        draft: .constant(RemotePlanDraft(delivery: .telegram, check: .signal))
                    ) { _, _ in }
                },
                .russianLight,
                named: "remote-plan"
            )
        }
    }
#endif
