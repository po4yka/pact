// SPDX-License-Identifier: MPL-2.0

public import Observation
public import PactCoreFFI

/// Progress contains no private label and lasts only for the current call.
enum VaultOperation: Equatable {
    case access(VaultEntry)
    case saveName, rotateData, rotateRecipient, verifyRecipient, prepareJournal, cleanJournal

    init(_ action: VaultAction, entry: VaultEntry?) {
        switch action {
        case .create: self = .access(entry == .resume ? .resume : .create)
        case .unlock: self = .access(.unlock)
        case .setLabel: self = .saveName
        case .rotateDataKey: self = .rotateData
        case .rotateRecipientSeed: self = .rotateRecipient
        case .verifyRecipientSeed: self = .verifyRecipient
        case .prepareJournal: self = .prepareJournal
        case .cleanJournal: self = .cleanJournal
        }
    }
}

/// The session shared by the scenes of the application.
@Observable
public final class VaultModel {
    /// A prompt-free action, invalidated on lock or a failed operation.
    public private(set) var entry: VaultEntry?
    /// Indicates that the local metadata check is in progress.
    public private(set) var checking = false

    /// The data from the last accepted call.
    public private(set) var status: VaultStatus?
    /// The category of the last rejected action.
    public private(set) var error: PactCoreError?
    /// Indicates that an operation is outstanding.
    public var isBusy: Bool { operation != nil }
    private(set) var operation: VaultOperation?
    private(set) var completed: VaultOperation?

    /// This switch applies to all scenes until the application exits.
    public var hapticsEnabled = true

    /// Keep the lesson across tabs and foreground checks, without a second store.
    var welcomeStep: WelcomeStep? = .meet
    var welcomePlayback = WelcomePlayback()
    var offersHelp: Bool { entry == .create || entry == .resume || error != nil }
    var welcome: WelcomeStep? {
        entry == .create && error == nil && !isBusy && !checking ? welcomeStep : nil
    }
    private(set) var checkedLastChange = false
    private(set) var signInCancelled = false

    /// Only the first ready access screen in this process gets an entrance animation.
    private(set) var presentedDisc = false

    func markDiscPresented() {
        guard screenVisible, entry == .create || entry == .unlock else { return }
        presentedDisc = true
    }

    /// A key change does not discard an edit. A lock clears it synchronously.
    private(set) var draft: String?
    private(set) var nameConflict = false

    func selectName(_ name: String) {
        guard let status, !isBusy else { return }
        draft = name == status.label ? nil : name
        nameConflict = false
        if completed == .saveName { completed = nil }
    }

    /// Indicates that the core verified the recipient seed in this session.
    public private(set) var verifiedSeed = false

    /// Access starts only after the scene reports that the screen is not captured.
    public private(set) var screenVisible = false

    private let cancelProbes: () -> Void
    private let makeVault: () throws(PactCoreError) -> any PactVault
    private var vault: (any PactVault)?
    /// Retired calls can still report an uncertain commit until Rust verifies a new snapshot.
    private final class Verification {}
    @ObservationIgnored private var verification = Verification()

    /// The factory supplies a fresh Rust controller after each lock.
    public init(
        cancelProbes: @escaping () -> Void,
        makeVault: @escaping () throws(PactCoreError) -> any PactVault
    ) {
        self.cancelProbes = cancelProbes
        self.makeVault = makeVault
    }

    /// Capture and loss of capture evidence invalidate the session and its prompts.
    /// Scene inactivity alone can come from our own authentication prompt.
    public func setScreenVisible(_ visible: Bool) {
        guard visible != screenVisible else { return }
        screenVisible = visible
        if !visible { lock() }
    }

    private func session() throws(PactCoreError) -> any PactVault {
        if let vault { return vault }
        let handle = try makeVault()
        vault = handle
        return handle
    }

    /// Reads the next action without opening the vault or prompting the user.
    /// The check opens no prompt, so it completes even if the view cancels its task when the scene
    /// becomes inactive. ``lock()`` still rejects its result.
    public func checkEntry() async {
        await Task { await readEntry() }.value
    }

    private func readEntry() async {
        guard screenVisible, !checking, !isBusy, status == nil else { return }
        checking = true
        entry = nil
        record(nil)
        do {
            let handle = try session()
            do throws(PactCoreError) {
                let next = try await handle.entry()
                guard vault === handle else { return }
                checking = false
                if error == .outcomeUnknown && next != .unlock {
                    lock()
                    return
                }
                entry = next
            } catch {
                guard vault === handle else { return }
                lock()
                record(error)
            }
        } catch {
            checking = false
            record(error)
        }
    }

    /// Deletes the keys of a vault that is no longer on the device. Call it only after the user
    /// confirms this. Then it reads the entry again.
    func deleteOrphanedKeys() async {
        await Task { await resetVault() }.value
    }

    private func resetVault() async {
        guard screenVisible, !checking, !isBusy, entry == .orphaned, let handle = vault else {
            return
        }
        checking = true
        do throws(PactCoreError) {
            try await handle.reset()
            guard vault === handle else { return }
            checking = false
            await readEntry()
        } catch {
            guard vault === handle else { return }
            lock()
            record(error)
        }
    }

    /// Captures the handle before dispatch. A later lock also invalidates queued calls.
    @discardableResult
    public func start(_ action: VaultAction) -> Task<Void, Never>? {
        guard screenVisible, !isBusy, !checking, entry != .orphaned, permits(action) else {
            return nil
        }
        let pending = verification
        do {
            let handle = try session()
            operation = VaultOperation(action, entry: entry)
            completed = nil
            checkedLastChange = false
            signInCancelled = false
            entry = nil
            record(nil)
            return Task {
                do throws(PactCoreError) {
                    let result = try await handle.perform(action)
                    guard vault === handle else { return }
                    if Task.isCancelled {
                        reject(.cancelled)
                        return
                    }
                    if status?.recipientGeneration != result.recipientGeneration {
                        verifiedSeed = false
                    }
                    verification = Verification()
                    checkedLastChange = error == .outcomeUnknown
                    error = nil
                    accept(result)
                } catch let failure {
                    guard vault === handle else {
                        if pending === verification, failure == .outcomeUnknown {
                            record(failure)
                        }
                        return
                    }
                    reject(failure)
                }
            }
        } catch let failure {
            record(failure)
            return nil
        }
    }

    private func permits(_ action: VaultAction) -> Bool {
        if error == .outcomeUnknown {
            guard case .unlock = action else { return false }
        }
        if case .prepareJournal = action { return status != nil && status?.journal == nil }
        if case .cleanJournal = action { return (status?.capacity?.removableBytes ?? 0) > 0 }
        if case .setLabel = action, nameConflict { return false }
        return true
    }

    private func reject(_ failure: PactCoreError) {
        let signingIn = status == nil
        lock()
        record(failure)
        signInCancelled = signingIn && error == .cancelled
    }

    private func accept(_ result: VaultStatus) {
        if operation == .saveName || result.label == draft {
            draft = nil
            nameConflict = false
        } else if draft != nil, result.label != status?.label {
            nameConflict = true
        }
        if operation == .verifyRecipient { verifiedSeed = true }
        status = result
        completed = operation
        operation = nil
    }

    private func record(_ failure: PactCoreError?) {
        if error != .outcomeUnknown { error = failure }
        if error == .outcomeUnknown && entry != .unlock { entry = nil }
    }

    /// Runs after a lock that the user asked for: the lock button of the
    /// vault. The application ends its trial session there (ADR-038).
    @ObservationIgnored public var onManualLock: (() -> Void)?

    /// The lock that the user asked for. It locks, then runs ``onManualLock``.
    public func lockManually() {
        lock()
        onManualLock?()
    }

    /// Drops all private view data and permanently invalidates the old handle.
    public func lock() {
        cancelProbes()
        let previous = vault
        vault = nil
        entry = nil
        checking = false
        status = nil
        verifiedSeed = false
        operation = nil
        completed = nil
        checkedLastChange = false
        signInCancelled = false
        draft = nil
        nameConflict = false
        record(nil)
        do {
            try previous?.lock()
        } catch let failure {
            record(failure)
        }
    }
}
