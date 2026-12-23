// SPDX-License-Identifier: MPL-2.0

import Foundation
@testable import PactCoreFFI
import Testing

@testable import PactVault

/// Lets a test deliver a native result after the application locks.
actor DelayedVault: PactVault {
    private var response: CheckedContinuation<Result<VaultStatus, PactCoreError>, Never>?
    private var started: CheckedContinuation<Void, Never>?

    private var next: VaultEntry
    private(set) var resets = 0
    private let resetFailure: PactCoreError?
    init(_ next: VaultEntry = .unlock, resetFailure: PactCoreError? = nil) {
        self.next = next
        self.resetFailure = resetFailure
    }
    func entry() async throws(PactCoreError) -> VaultEntry { next }

    func reset() async throws(PactCoreError) {
        resets += 1
        if let resetFailure { throw resetFailure }
        next = .create
    }

    func perform(_ action: VaultAction) async throws(PactCoreError) -> VaultStatus {
        let result = await withCheckedContinuation { continuation in
            response = continuation
            started?.resume()
            started = nil
        }
        return try result.get()
    }

    func fail(_ failure: PactCoreError = .outcomeUnknown) {
        response?.resume(returning: .failure(failure))
        response = nil
    }

    func waitForRequest() async {
        if response == nil {
            await withCheckedContinuation { started = $0 }
        }
    }

    func finish(
        generation: UInt64 = 1,
        label: String = "Private label",
        journal: [VaultContact]? = nil,
        capacity: VaultCapacity? = nil
    ) {
        var status = VaultStatus(
            keyGeneration: 7,
            label: label,
            recipientGeneration: generation,
            retiringGeneration: nil,
            journal: journal
        )
        status.capacity = capacity
        response?.resume(returning: .success(status))
        response = nil
    }

    func prepareJournal() async throws(PactCoreError) -> VaultStatus {
        throw .unsupportedCapability
    }

    nonisolated func lock() {}
}

@Suite struct VaultModelTests {
    @Test(arguments: [VaultEntry.create, .resume, .unlock])
    func entryIsAvailableOnlyWhileTheScreenIsVisible(next: VaultEntry) async {
        let handle = DelayedVault(next)
        let model = VaultModel(cancelProbes: {}) { handle }
        await model.checkEntry()
        #expect(model.entry == nil)
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(model.entry == next)
        #expect(model.status == nil)
        model.setScreenVisible(false)
        #expect(model.entry == nil)
        #expect(!model.checking)
    }

    @Test func continuingSetupKeepsItsOwnProgressUntilCompletion() async throws {
        let handle = DelayedVault(.resume)
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        await model.checkEntry()
        let task = try #require(model.start(.create))
        await handle.waitForRequest()
        #expect(model.entry == nil)
        #expect(model.operation == .access(.resume))
        #expect(model.completed == nil)
        await handle.finish()
        await task.value
        #expect(model.operation == nil)
        #expect(model.completed == .access(.resume))
    }

    @Test func aKeyChangeKeepsTheDraftUntilSaveOrLock() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let open = try #require(model.start(.unlock))
        await handle.waitForRequest()
        await handle.finish()
        await open.value
        model.selectName("Work")
        let rotate = try #require(model.start(.rotateRecipientSeed))
        await handle.waitForRequest()
        #expect(model.operation == .rotateRecipient)
        #expect(model.completed == nil)
        model.selectName("Family")
        await handle.finish(generation: 2)
        await rotate.value
        #expect(model.draft == "Work")
        #expect(!model.nameConflict)
        #expect(model.completed == .rotateRecipient)
        let save = try #require(model.start(.setLabel("Work")))
        await handle.waitForRequest()
        await handle.finish(generation: 2, label: "Work")
        await save.value
        #expect(model.draft == nil)
        #expect(model.completed == .saveName)
        model.selectName("Family")
        model.lock()
        #expect(model.draft == nil)
        #expect(model.completed == nil)
        model.selectName("Work")
        #expect(model.draft == nil)
    }

    @Test func anotherStoredNameRequiresAnExplicitChoice() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let open = try #require(model.start(.unlock))
        await handle.waitForRequest()
        await handle.finish(label: "Personal")
        await open.value
        model.selectName("Work")
        let verify = try #require(model.start(.verifyRecipientSeed))
        await handle.waitForRequest()
        await handle.finish(label: "Family")
        await verify.value
        #expect(model.draft == "Work")
        #expect(model.nameConflict)
        #expect(model.start(.setLabel("Work")) == nil)
        model.selectName("Family")
        #expect(model.draft == nil)
        #expect(!model.nameConflict)
    }

    @Test func aLateUncertainCommitRevokesAnEarlierOfferToCreate() async throws {
        let first = DelayedVault()
        var next = first
        let model = VaultModel(cancelProbes: {}) { next }
        model.setScreenVisible(true)
        let request = try #require(model.start(.create))
        await first.waitForRequest()
        model.lock()
        next = DelayedVault(.create)
        await model.checkEntry()
        #expect(model.entry == .create)
        await first.fail()
        await request.value
        #expect(model.entry == nil)
        #expect(model.error == .outcomeUnknown)
        #expect(model.start(.create) == nil)
        await model.checkEntry()
        #expect(model.entry == nil)
    }

    @Test func aFailedCheckOffersNoCreationAndCanBeRepeated() async {
        var attempts = 0
        let model = VaultModel(cancelProbes: {}) { () throws(PactCoreError) -> any PactVault in
            attempts += 1
            if attempts == 1 { throw .storageFailure }
            return DelayedVault()
        }
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(model.error == .storageFailure)
        #expect(model.entry == nil)
        await model.checkEntry()
        #expect(model.entry == .unlock)
        #expect(model.error == nil)
    }

    @Test func captureBlocksNewActionsAndClosesTheActiveHandle() async throws {
        let handle = DelayedVault()
        var cancelled = false
        let model = VaultModel(cancelProbes: { cancelled = true }) { handle }
        #expect(model.start(.unlock) == nil)
        model.setScreenVisible(true)
        let unlock = try #require(model.start(.unlock))
        await handle.waitForRequest()
        await handle.finish()
        await unlock.value
        #expect(model.status != nil)

        let rotation = try #require(model.start(.rotateRecipientSeed))
        await handle.waitForRequest()
        model.setScreenVisible(false)
        #expect(cancelled)
        #expect(model.status == nil)
        #expect(model.start(.rotateRecipientSeed) == nil)
        #expect(model.start(.unlock) == nil)
        model.setScreenVisible(true)
        await handle.finish(generation: 2)
        await rotation.value
        #expect(model.status == nil)
        #expect(!model.isBusy)
    }

    @Test func rotationClearsVerificationOfThePreviousSeed() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let verify = try #require(model.start(.verifyRecipientSeed))
        await handle.waitForRequest()
        await handle.finish()
        await verify.value
        #expect(model.verifiedSeed)
        let rotate = try #require(model.start(.rotateRecipientSeed))
        await handle.waitForRequest()
        await handle.finish(generation: 2)
        await rotate.value
        #expect(model.status?.recipientGeneration == 2)
        #expect(!model.verifiedSeed)
    }

    @Test func lockCancelsProbesEvenWithoutAVaultHandle() {
        var cancelled = false
        let model = VaultModel(cancelProbes: { cancelled = true }) { DelayedVault() }
        model.lock()
        #expect(cancelled)
    }

    @Test func lockErasesTheLabelAndRejectsALateSuccess() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let request = try #require(model.start(.unlock))
        await handle.waitForRequest()
        model.lock()
        await handle.finish()
        await request.value
        #expect(model.status == nil)
        #expect(!model.isBusy)
    }

    @Test(arguments: [false, true])
    func lockPreservesOnlyTheLastSessionsCommitWarning(reopened: Bool) async throws {
        let first = DelayedVault()
        let second = DelayedVault()
        var next = first
        let model = VaultModel(cancelProbes: {}) { next }
        model.setScreenVisible(true)
        let request = try #require(model.start(.create))
        await first.waitForRequest()
        model.lock()
        if reopened {
            next = second
            let unlock = try #require(model.start(.unlock))
            await second.waitForRequest()
            await second.finish()
            await unlock.value
            model.lock()
        }
        await first.fail()
        await request.value
        #expect(model.error == (reopened ? nil : .outcomeUnknown))
        #expect(model.status == nil)
        #expect(!model.isBusy)
    }

    @Test(arguments: [false, true])
    func onlyVerifiedStateClearsAnUncertainCommit(late: Bool) async throws {
        let first = DelayedVault()
        let retry = DelayedVault()
        let final = DelayedVault()
        var next = first
        let model = VaultModel(cancelProbes: {}) { next }
        model.setScreenVisible(true)
        let request = try #require(model.start(.rotateDataKey))
        await first.waitForRequest()
        model.lock()
        if !late {
            await first.fail()
            await request.value
            model.lock()
            #expect(model.error == .outcomeUnknown)
        }

        next = retry
        let attempt = try #require(model.start(.unlock))
        await retry.waitForRequest()
        await retry.fail(.cancelled)
        await attempt.value
        if late {
            await first.fail()
            await request.value
        }
        model.lock()
        #expect(model.error == .outcomeUnknown)
        #expect(model.status == nil)

        #expect(model.start(.rotateDataKey) == nil)
        #expect(model.start(.rotateRecipientSeed) == nil)
        #expect(model.start(.setLabel("Family")) == nil)
        #expect(model.start(.verifyRecipientSeed) == nil)
        next = final
        let unlock = try #require(model.start(.unlock))
        await final.waitForRequest()
        #expect(model.error == .outcomeUnknown)
        await final.finish()
        await unlock.value
        #expect(model.error == nil)
        #expect(model.status != nil)
        #expect(model.checkedLastChange)
        model.lock()
        #expect(!model.checkedLastChange)
    }

    @Test func hapticsAreLocalAndSurviveLock() {
        let model = VaultModel(cancelProbes: {}) { DelayedVault() }
        #expect(model.hapticsEnabled)
        model.hapticsEnabled = false
        model.lock()
        #expect(!model.hapticsEnabled)
    }

    @Test func cancellingAnEditDoesNotReportAFailedSignIn() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let open = try #require(model.start(.unlock))
        await handle.waitForRequest()
        await handle.finish()
        await open.value
        let rotate = try #require(model.start(.rotateDataKey))
        await handle.waitForRequest()
        await handle.fail(.cancelled)
        await rotate.value
        #expect(model.error == .cancelled)
        #expect(!model.signInCancelled)
        #expect(model.status == nil)
    }

    @Test func cancellationRejectsALateNativeResult() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let request = try #require(model.start(.unlock))
        await handle.waitForRequest()
        request.cancel()
        await handle.finish()
        await request.value
        #expect(model.error == .cancelled)
        #expect(model.signInCancelled)
        #expect(model.status == nil)
        #expect(!model.isBusy)
    }

    @Test func aCompletedCallExposesOnlyTheReturnedValuesUntilLock() async throws {
        let handle = DelayedVault()
        let model = VaultModel(cancelProbes: {}) { handle }
        model.setScreenVisible(true)
        let request = try #require(model.start(.unlock))
        await handle.waitForRequest()
        #expect(model.start(.rotateDataKey) == nil)
        await handle.finish()
        await request.value
        #expect(
            model.status
                == VaultStatus(
                    keyGeneration: 7,
                    label: "Private label",
                    recipientGeneration: 1,
                    retiringGeneration: nil
                )
        )
        model.lock()
        #expect(model.status == nil)
    }
}

@Suite struct VaultPresentationTests {
    @Test(arguments: [VaultEntry.create, .unlock])
    func entrancePlaysOnlyOnceAcrossCancellationLockAndCapture(entry: VaultEntry) async throws {
        let handle = DelayedVault(entry)
        let model = VaultModel(cancelProbes: {}) { handle }
        model.markDiscPresented()
        #expect(!model.presentedDisc)
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(!model.presentedDisc)
        model.markDiscPresented()
        #expect(model.presentedDisc)
        let attempt = try #require(model.start(entry == .create ? .create : .unlock))
        await handle.waitForRequest()
        await handle.fail(.cancelled)
        await attempt.value
        #expect(model.presentedDisc)
        model.lock()
        model.setScreenVisible(false)
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(model.presentedDisc)
        #expect(model.status == nil)
    }

    @Test(arguments: [VaultEntry.create, .resume, .unlock])
    func welcomeRequiresAVisibleEmptyStore(entry: VaultEntry) async {
        let model = VaultModel(cancelProbes: {}) { DelayedVault(entry) }
        #expect(model.welcome == nil)
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(model.welcome == (entry == .create ? .meet : nil))
        #expect(model.offersHelp == (entry != .unlock))
        model.setScreenVisible(false)
        #expect(model.welcome == nil)
    }

    @Test func bothPhonesFinishTheComparisonBeforeThePaperArrives() throws {
        let step = WelcomeStep.compare
        let duration = try #require(step.beat)
        #expect(step.cues.count == 5)
        #expect(Duration.milliseconds(step.cues.reduce(0, +)) < duration)
        let last = WelcomePose(step, CGFloat(step.cues.count))
        #expect(last.beat(5) == 1)
        #expect(WelcomeFrame(last).paperOpacity == 0)
        let choice = WelcomeFrame(WelcomePose(.practice, 2))
        #expect(choice.mark == 1)
        #expect(choice.device(false).x < 60 && choice.device(true).x > 60)
    }

    @Test func adjacentScenesShareTheirOutlinesAndCanReverseInFlight() throws {
        for step in WelcomeStep.allCases.dropLast() {
            let a = WelcomePose(step, CGFloat(step.cues.count))
            let b = WelcomePose(try #require(step.next))
            var track = WelcomeTrack(a)
            track.advance(b)
            #expect(track.frame(at: 0) == WelcomeFrame(a))
            #expect(track.frame(at: 1) == WelcomeFrame(b))
            let half = track.frame(at: 0.5)
            track.advance(a)
            #expect(track.frame(at: 0.5) == half)
            #expect(track.cursor == 0)
            #expect(track.frame(at: CGFloat(track.cursor)) == WelcomeFrame(a))
            var repeated = track
            repeated.advance(b)
            #expect(repeated.frame(at: 0.5) == half)
            #expect(repeated.cursor == 1)
            for right in [false, true] {
                #expect(half.device(right) == a.device(right).toward(b.device(right), 0.5))
                #expect(half.device(right) == track.frame(at: 0.5).device(right))
                let quarter = a.device(right).toward(b.device(right), 0.25)
                #expect(track.frame(at: 0.25).device(right) == quarter)
            }
        }
    }

    @Test func backWithdrawsTheCancelledTitleAndReturnsThePhoneWithoutAnExtraStop() {
        let call = WelcomePose(.call, 6)
        let pair = WelcomePose(.pair)
        var track = WelcomeTrack(call)
        track.advance(pair)
        track.advance(call)
        var x = track.frame(at: 0.5).device(true).x
        var title = WelcomeTypography(track.frame(at: 0.5)).visibility(.lead, old: false)
        for percent in (1...49).reversed() {
            let frame = track.frame(at: CGFloat(percent) / 100)
            let visible = WelcomeTypography(frame).visibility(.lead, old: false)
            #expect(frame.device(true).x < x)
            #expect(visible <= title)
            x = frame.device(true).x
            title = visible
        }
        #expect(title == 0)
        var partial = WelcomeTrack(WelcomePose(.call, 2))
        partial.advance(pair)
        let half = partial.frame(at: 0.5)
        partial.advance(call)
        #expect(partial.frame(at: 0.5) == half)
        #expect(partial.frame(at: CGFloat(partial.cursor)) == WelcomeFrame(call))
    }

    @Test func controlsFollowTheSameFrameInBothDirections() {
        let decided = WelcomePose(.decide, 2)
        let ready = WelcomePose(.ready)
        let call = WelcomePose(.call)
        let end = WelcomePose(.practice, 2)
        let opening = WelcomeFrame.between(decided, ready, 0.35)
        #expect(WelcomeControl.primary.visibility(opening) > 0)
        #expect(WelcomeControl.secondary.visibility(opening) == 0)
        #expect(opening.paperOpacity == 1 && opening.paperTravel == 0)
        let unsealed = WelcomePose(.decide, 1)
        #expect(WelcomeFrame.between(unsealed, unsealed, 0).paperTravel == 0.72)
        #expect(WelcomeFrame.between(unsealed, decided, 0.5).paperTravel == 0.36)
        #expect(WelcomeFrame.between(call, call, 0).paperOpacity == 0)
        let middle = WelcomeFrame.between(ready, call, 0.5)
        #expect(middle.sceneOpacity == 0 && middle.paperOpacity == 0.25)
        #expect(middle.paperOpacity == WelcomeFrame.between(call, ready, 0.5).paperOpacity)
        #expect(opening.outgoing == 1 && opening.incoming == 0)
        for percent in 0...100 {
            let t = CGFloat(percent) / 100
            let scene = WelcomeFrame.between(call, WelcomePose(.pair), t)
            for control in [WelcomeControl.meter, .arrows, .playback, .skip, .brand] {
                #expect(control.visibility(scene) == 1)
            }
            for (a, b) in [
                (ready, call), (call, ready), (WelcomePose(.expiry), end),
                (end, WelcomePose(.expiry)),
            ] {
                let frame = WelcomeFrame.between(a, b, t)
                let buttons = max(
                    WelcomeControl.primary.visibility(frame),
                    WelcomeControl.secondary.visibility(frame)
                )
                for control in [WelcomeControl.meter, .playback, .arrows] {
                    #expect(buttons * control.visibility(frame) == 0)
                }
                #expect(
                    WelcomeControl.brand.visibility(frame) * WelcomeControl.back.visibility(frame)
                        == 0
                )
            }
        }
        let first = WelcomeFrame(WelcomePose(.practice, 1))
        #expect(WelcomeControl.primary.visibility(first) == 1)
        #expect(WelcomeControl.secondary.visibility(first) == 0)
        #expect(WelcomeControl.secondary.visibility(WelcomeFrame(end)) == 1)
    }

    @Test func textUsesTheIconPositionAndKeepsPhrasesSeparate() {
        let call = WelcomePose(.call, 6)
        var track = WelcomeTrack(call)
        track.advance(WelcomePose(.pair))
        var back = WelcomeTrack(WelcomePose(.pair))
        back.advance(call)
        var interrupted = track
        interrupted.advance(call)
        for percent in 1...99 {
            let position = CGFloat(percent) / 100
            let type = WelcomeTypography(track.frame(at: position))
            #expect(abs(type.progress - position) < 0.0001)
            for line in WelcomeLine.allCases {
                let outgoing = type.visibility(line, old: true)
                for next in WelcomeLine.allCases {
                    #expect(outgoing * type.visibility(next, old: false) == 0)
                }
            }
            #expect(WelcomeTypography(back.frame(at: position)).direction == -1)
            let reverse = WelcomeTypography(interrupted.frame(at: position))
            for line in WelcomeLine.allCases {
                let delta = type.visibility(line, old: false) - reverse.visibility(line, old: false)
                #expect(abs(delta) < 0.0001)
            }
        }
        let half = WelcomeTypography(track.frame(at: 0.5))
        #expect(half.visibility(.lead, old: false) > half.visibility(.focus, old: false))
        #expect(half.visibility(.body, old: false) == 0)
        #expect(WelcomeTypography(track.frame(at: 1)).visibility(.body, old: false) == 1)
        var opening = WelcomeTrack(WelcomePose(.meet, 2))
        opening.advance(WelcomePose(.compare))
        #expect(WelcomeTypography(opening.frame(at: 0.5)).emphasis == 0.5)
        #expect(WelcomeTypography(opening.frame(at: 0.5)).reveal == 1)
    }

    @Test func aPausedCueResumesWithOnlyItsRemainingDelay() {
        let progress = WelcomePlayback()
        let interval = WelcomeStep.request.cues[0]
        for _ in 0..<5 {
            #expect(!progress.didWait(progress.remaining(interval), interval: interval))
        }
        progress.paused = true
        #expect(progress.elapsed == 100)
        progress.paused = false
        #expect(!progress.didWait(139, interval: interval))
        #expect(progress.remaining(interval) == 1)
        #expect(progress.didWait(1, interval: interval))
        #expect(progress.elapsed == 0)
    }

    @Test func aLockKeepsOnlyTheLessonPositionUntilTheNextEntryCheck() async {
        let model = VaultModel(cancelProbes: {}) { DelayedVault(.create) }
        model.setScreenVisible(true)
        await model.checkEntry()
        model.welcomeStep = .request
        model.welcomePlayback.paused = true
        model.welcomePlayback.ticks = 71
        model.welcomePlayback.cue = 2
        model.lock()
        #expect(model.welcome == nil)
        await model.checkEntry()
        #expect(model.welcome == .request)
        #expect(model.welcomePlayback.paused)
        #expect(model.welcomePlayback.ticks == 71)
        #expect(model.welcomePlayback.cue == 2)
        #expect(model.status == nil)
    }

    @Test func welcomeSurvivesChecksAndStaysClosedAfterCompletion() async {
        let model = VaultModel(cancelProbes: {}) { DelayedVault(.create) }
        model.setScreenVisible(true)
        await model.checkEntry()
        #expect(model.welcome == .meet)
        model.welcomeStep = model.welcome?.next
        model.lock()
        #expect(model.welcome == nil)
        await model.checkEntry()
        #expect(model.welcome == .compare)
        #expect(model.welcome?.previous == nil)
        #expect(model.welcome?.beat != nil)
        model.welcomeStep = model.welcome?.next
        #expect(model.welcome == .decide)
        model.welcomeStep = model.welcome?.next
        #expect(model.welcome == .ready)
        #expect(model.welcome?.beat == nil)
        for scene in WelcomeStep.scenes {
            #expect(scene.previous == model.welcome)
            model.welcomeStep = model.welcome?.next
            #expect(model.welcome == scene)
            #expect(scene.scene != nil)
        }
        model.welcomeStep = model.welcome?.next
        #expect(model.welcome == .practice)
        model.welcomeStep = model.welcome?.next
        await model.checkEntry()
        #expect(model.welcome == nil)
        #expect(model.entry == .create)
    }
}
