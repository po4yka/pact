// SPDX-License-Identifier: MPL-2.0

public import Observation
public import PactCoreFFI

/// The model of the screen that shows one cryptographic profile.
///
/// A route contains only the identifier of the profile. The model shows a
/// profile only if the core reports a profile with this identifier.
@Observable
public final class ProfileModel {
    /// The state of the screen.
    public enum State: Equatable {
        case loading
        case loaded(CryptoProfile)
        /// The core does not know the profile of the route. The screen shows
        /// no profile.
        case unknownProfile
        /// The core rejected the call. The screen shows no profile.
        case failed(PactCoreError)
    }

    /// The identifier of the profile that the route names.
    public let profileID: ProfileID
    /// The current state. Only the model changes it.
    public private(set) var state: State = .loading

    private let core: any PactCore

    /// Creates a model for the profile `profileID` that asks `core` for the data.
    public init(profileID: ProfileID, core: any PactCore) {
        self.profileID = profileID
        self.core = core
    }

    /// Asks the core for the profile. The screen calls this when it appears.
    public func load() async {
        state = .loading
        do {
            let info = try await core.coreInfo()
            if let profile = info.profiles.first(where: { $0.id == profileID }) {
                state = .loaded(profile)
            } else {
                state = .unknownProfile
            }
        } catch {
            state = .failed(error)
        }
    }
}
