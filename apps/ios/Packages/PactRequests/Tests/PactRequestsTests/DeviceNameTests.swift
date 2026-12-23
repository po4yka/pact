// SPDX-License-Identifier: MPL-2.0

#if DEBUG
    import Foundation
    import PactCoreFFI
    import SwiftUI
    import Synchronization
    import Testing

    @testable import PactRequests

    @MainActor
    @Suite(.enabled(if: TrialEngines.isCompiled, "Needs the trial XCFramework"))
    struct DeviceNameDraftTests {
        private let draft = DeviceNameDraft(normalize: TrialDeviceName.normalized)

        @Test func theNameStartsEmptyAndTheErrorWaitsForAnAttempt() {
            #expect(draft.text.isEmpty)
            #expect(draft.shownIssue == nil)
            #expect(draft.submit() == nil)
            #expect(draft.refusals == 1)
            #expect(draft.shownIssue == .blank)
        }

        @Test func theCoreGivesTheNormalForm() {
            draft.text = "  Anna’s \t iPhone "
            #expect(draft.submit() == "Anna’s iPhone")
            draft.text = String(repeating: "я", count: 32)
            #expect(draft.submit() == draft.text)
        }

        @Test(arguments: [
            ("", DeviceNameIssue.blank), (" \n\t\u{00A0}", .blank),
            (String(repeating: "я", count: 33), .tooLong),
            (String(repeating: "a", count: 65), .tooLong),
            ("\u{2800}", .character), ("\u{3164}", .character), ("Anna\u{200B}", .character),
            ("\u{200C}\u{200D}", .character), ("Anna\u{200D}", .character),
        ])
        func aNameThatTheCoreRefusesHasAReason(text: String, issue: DeviceNameIssue) {
            draft.text = text
            #expect(draft.issue == issue)
            #expect(draft.submit() == nil)
            #expect(draft.refusals == 1)
        }
    }

    @MainActor
    struct PairingDeviceNameTests {
        private let session = FakePairingSession()

        private func model() -> PairingModel {
            PairingModel(
                session: session,
                deviceName: DeviceNameDraft(normalize: session.normalizedDeviceName),
                sleep: { _ in try? await Task.sleep(for: .seconds(3600)) }
            ) {}
        }

        @Test func theFirstOfferHasTheNameAndThenTheNameIsFixed() async throws {
            let model = model()
            try #require(model.deviceName).text = " Anna’s  iPhone "
            await model.start()
            #expect(session.names == ["Anna’s iPhone"])
            #expect(model.step == .show(exchange: 1, scanned: false))
            #expect(model.deviceName == nil)
        }

        @Test func anInvalidNameMakesNoOffer() async throws {
            let model = model()
            let draft = try #require(model.deviceName)
            draft.text = " "
            await model.start()
            #expect(session.calls.isEmpty)
            #expect(model.step == .start)
            #expect(draft.refusals == 1)
        }

        @Test func aFailedOfferKeepsTheNameForTheNextStart() async throws {
            session.state.withLock { $0.offerResult = .failure(.failure) }
            let model = model()
            try #require(model.deviceName).text = "Anna"
            await model.start()
            #expect(model.step == .stopped(.failure))
            model.startAgain()
            #expect(model.deviceName?.text == "Anna")
        }

        @Test func anOfferWithAnUnknownResultFixesTheName() async throws {
            session.state.withLock { $0.offerResult = .failure(.outcomeUnknown) }
            let model = model()
            try #require(model.deviceName).text = "Anna"
            await model.start()
            #expect(model.deviceName == nil)
            session.state.withLock { $0.offerResult = .success(Data([1])) }
            model.startAgain()
            await model.start()
            #expect(session.names == ["Anna", "Anna"])
        }
    }

    @MainActor
    struct SavedDeviceNameTests {
        @Test func aFailedOperationKeepsTheTypedName() async {
            let session = FakeJournalSession()
            let model = SavedInbox(session: session)
            await model.update(.list)
            model.deviceName.text = "Anna"
            session.state.withLock { $0.fails = true }
            #expect(await model.portable(.remote(.create, Data(), "", Data())) == nil)
            #expect(model.snapshot != nil)
            #expect(model.deviceName.text == "Anna")
        }

        @Test func theNameShowsOnlyBeforeTheFirstCard() async throws {
            let session = FakeJournalSession()
            let model = SavedInbox(session: session)
            await model.update(.list)
            await model.update(.pair)
            let pairing = try #require(model.pairing)
            try #require(pairing.deviceName).text = "Anna"
            await pairing.start()
            #expect(session.names == ["Anna"])

            let later = SavedInbox(session: session)
            await later.update(.list)
            await later.update(.pair)
            #expect(later.pairing != nil)
            #expect(later.pairing?.deviceName == nil)
            #expect(later.acceptsDeviceName())
        }

        @Test func aRemoteInvitationHasTheChosenName() async {
            let session = FakeJournalSession()
            let model = SavedInbox(session: session)
            await model.update(.list)
            model.deviceName.text = "\n"
            #expect(!model.acceptsDeviceName())
            model.deviceName.text = "Anna"
            #expect(model.acceptsDeviceName())
            _ = await model.portable(.remote(.create, Data(), "", Data()))
            #expect(session.names == ["Anna"])
        }

        @Test func aLockForgetsTheTypedName() async {
            let model = SavedInbox(session: FakeJournalSession())
            await model.update(.list)
            model.deviceName.text = "Anna"
            model.lock()
            #expect(model.deviceName.text.isEmpty)
        }
    }

    /// The first step of the pairing with the name of this phone, and with each error.
    @MainActor
    struct PairingStartSnapshotTests {
        private func screen(_ text: String, submitted: Bool = false) -> some View {
            let session = FakePairingSession()
            let draft = DeviceNameDraft(normalize: session.normalizedDeviceName)
            draft.text = text
            if submitted { _ = draft.submit() }
            return PairingFlowView(
                model: PairingModel(session: session, deviceName: draft) {},
                scanner: PairingScanner { _ in EmptyView() },
                onOpenSettings: {}
            )
        }

        @Test(arguments: SnapshotVariant.all)
        func theStartHasTheNameOfThisPhone(variant: SnapshotVariant) {
            assertScreen(screen(""), variant, named: "pairing-start")
        }

        @Test(arguments: SnapshotVariant.all)
        func aLongNameHasAnError(variant: SnapshotVariant) {
            assertScreen(
                screen(String(repeating: "a", count: 65)),
                variant,
                named: "pairing-start-long"
            )
        }

        @Test(arguments: [SnapshotVariant.light, .russianLight])
        func aBlankNameHasAnError(variant: SnapshotVariant) {
            assertScreen(screen("", submitted: true), variant, named: "pairing-start-blank")
        }
    }
#endif
