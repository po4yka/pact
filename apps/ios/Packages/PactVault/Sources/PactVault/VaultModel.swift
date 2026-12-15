// SPDX-License-Identifier: MPL-2.0

public import Observation
public import PactCoreFFI

/// The session shared by the scenes of the application.
@Observable
public final class VaultModel {
    /// The data from the last accepted call.
    public private(set) var status: VaultStatus?
    /// The category of the last rejected action.
    public private(set) var error: PactCoreError?
    /// Indicates that an operation is outstanding.
    public private(set) var isBusy = false
    /// Indicates that the core verified the recipient seed in this session.
    public private(set) var verifiedSeed = false

    private let cancelProbes: () -> Void
    private let makeVault: () throws(PactCoreError) -> any PactVault
    private var vault: (any PactVault)?
    @ObservationIgnored private weak var retired: (any PactVault)?

    /// The factory supplies a fresh Rust controller after each lock.
    public init(
        cancelProbes: @escaping () -> Void,
        makeVault: @escaping () throws(PactCoreError) -> any PactVault
    ) {
        self.cancelProbes = cancelProbes
        self.makeVault = makeVault
    }

    /// Captures the handle before dispatch. A later lock also invalidates queued calls.
    @discardableResult
    public func start(_ action: VaultAction) -> Task<Void, Never>? {
        guard !isBusy else { return nil }
        retired = nil
        do {
            let handle: any PactVault
            if let vault {
                handle = vault
            } else {
                handle = try makeVault()
                vault = handle
            }
            isBusy = true
            error = nil
            return Task {
                do throws(PactCoreError) {
                    let result = try await handle.perform(action)
                    guard vault === handle else { return }
                    if Task.isCancelled {
                        lock()
                        error = .cancelled
                        return
                    }
                    if status?.recipientGeneration != result.recipientGeneration {
                        verifiedSeed = false
                    }
                    status = result
                    if case .verifyRecipientSeed = action { verifiedSeed = true }
                    isBusy = false
                } catch let failure {
                    guard vault === handle else {
                        if retired === handle, failure == .outcomeUnknown { error = failure }
                        return
                    }
                    lock()
                    error = failure
                }
            }
        } catch let failure {
            error = failure
            return nil
        }
    }

    /// Drops all private view data and permanently invalidates the old handle.
    public func lock() {
        cancelProbes()
        let previous = vault
        if let previous { retired = previous }
        vault = nil
        status = nil
        verifiedSeed = false
        isBusy = false
        error = nil
        do {
            try previous?.lock()
        } catch let failure {
            error = failure
        }
    }
}
