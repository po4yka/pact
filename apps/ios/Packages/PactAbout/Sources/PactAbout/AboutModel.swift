// SPDX-License-Identifier: MPL-2.0

public import Observation
public import PactCoreFFI

/// The model of the screen that shows the Rust core.
@Observable
public final class AboutModel {
    /// The state of the screen.
    public enum State: Equatable {
        case loading
        case loaded(CoreInfo)
        /// The core rejected the call. The screen shows no data of the core.
        case failed(PactCoreError)
    }

    /// The current state. Only the model changes it.
    public private(set) var state: State = .loading

    private let core: any PactCore

    /// Creates a model that asks `core` for its description.
    public init(core: any PactCore) {
        self.core = core
    }

    /// Asks the core for its description. The screen calls this when it
    /// appears and when the user asks again after a failure.
    public func load() async {
        state = .loading
        do {
            state = .loaded(try await core.coreInfo())
        } catch {
            state = .failed(error)
        }
    }
}
