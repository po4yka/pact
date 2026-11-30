// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

struct ProfileScreen: View {
    let profileID: ProfileID
    let core: any PactCore

    @State private var model: ProfileModel?

    var body: some View {
        ProfileContent(state: model?.state ?? .loading)
            .navigationTitle(title)
            .task {
                let model = model ?? ProfileModel(profileID: profileID, core: core)
                self.model = model
                if case .loaded = model.state {
                    return
                }
                await model.load()
            }
    }

    /// The name of the profile is the title only when the core reported the
    /// profile. In each other state, the screen shows no data of a profile.
    private var title: Text {
        if case .loaded(let profile) = model?.state {
            Text(verbatim: profile.id.rawValue)
        } else {
            Text("Profile")
        }
    }
}

/// The content of the profile screen for one state.
struct ProfileContent: View {
    let state: ProfileModel.State

    var body: some View {
        switch state {
        case .loading:
            ProgressView("Loading")
        case .loaded(let profile):
            List {
                LabeledContent("Purpose") { Text(profile.purpose.label) }
                Section {
                    LabeledContent("Status") { Text(profile.status.label) }
                } footer: {
                    Text(profile.status.explanation)
                }
            }
        case .unknownProfile:
            ContentUnavailableView {
                Label("Unknown profile", systemImage: "questionmark.circle")
            } description: {
                Text("This version of Pact does not know this profile.")
            }
        case .failed(let error):
            ContentUnavailableView {
                Label("Pact cannot show this data", systemImage: "exclamationmark.triangle")
            } description: {
                Text(error.message)
            }
        }
    }
}
