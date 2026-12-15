// SPDX-License-Identifier: MPL-2.0

public import Observation
public import PactCoreFFI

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
    public private(set) var isBusy = false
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
    public func checkEntry() async {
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

    /// Captures the handle before dispatch. A later lock also invalidates queued calls.
    @discardableResult
    public func start(_ action: VaultAction) -> Task<Void, Never>? {
        guard screenVisible, !isBusy, !checking else { return nil }
        if case .create = action, error == .outcomeUnknown { return nil }
        let pending = verification
        do {
            let handle = try session()
            entry = nil
            isBusy = true
            record(nil)
            return Task {
                do throws(PactCoreError) {
                    let result = try await handle.perform(action)
                    guard vault === handle else { return }
                    if Task.isCancelled {
                        lock()
                        record(.cancelled)
                        return
                    }
                    if status?.recipientGeneration != result.recipientGeneration {
                        verifiedSeed = false
                    }
                    verification = Verification()
                    error = nil
                    status = result
                    if case .verifyRecipientSeed = action { verifiedSeed = true }
                    isBusy = false
                } catch let failure {
                    guard vault === handle else {
                        if pending === verification, failure == .outcomeUnknown {
                            record(failure)
                        }
                        return
                    }
                    lock()
                    record(failure)
                }
            }
        } catch let failure {
            record(failure)
            return nil
        }
    }

    private func record(_ failure: PactCoreError?) {
        if error != .outcomeUnknown { error = failure }
        if error == .outcomeUnknown && entry != .unlock { entry = nil }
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
        isBusy = false
        record(nil)
        do {
            try previous?.lock()
        } catch let failure {
            record(failure)
        }
    }
}
