// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

struct AboutScreen: View {
    let core: any PactCore
    let onOpenProfile: (ProfileID) -> Void

    @State private var model: AboutModel?
    @State private var attempt = 0

    var body: some View {
        AboutContent(
            state: model?.state ?? .loading,
            onOpenProfile: onOpenProfile,
            onRetry: { attempt += 1 }
        )
        .navigationTitle("About Pact")
        .task(id: attempt) {
            let model = model ?? AboutModel(core: core)
            self.model = model
            if case .loaded = model.state {
                return
            }
            await model.load()
        }
    }
}

/// The content of the About screen for one state. It has no model, so tests
/// and previews can show each state.
struct AboutContent: View {
    let state: AboutModel.State
    let onOpenProfile: (ProfileID) -> Void
    let onRetry: () -> Void

    var body: some View {
        switch state {
        case .loading:
            ProgressView("Loading")
        case .loaded(let info):
            List {
                Section {
                    LabeledContent("Version of the Rust core") {
                        Text(verbatim: info.coreVersion).foregroundStyle(.primary)
                    }
                }
                Section {
                    ForEach(info.profiles) { profile in
                        ProfileRow(profile: profile) { onOpenProfile(profile.id) }
                    }
                } header: {
                    Text("Cryptographic profiles").foregroundStyle(Color.primary).font(.headline)
                }
            }
        case .failed(let error):
            ContentUnavailableView {
                Label("Pact cannot show this data", systemImage: "exclamationmark.triangle")
            } description: {
                Text(error.message)
            } actions: {
                Button("Try again", action: onRetry)
            }
        }
    }
}

private struct ProfileRow: View {
    let profile: CryptoProfile
    let onOpen: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: profile.id.rawValue).font(.headline)
                    Text(profile.purpose.label).font(.callout)
                    Text(profile.status.label).font(.subheadline.weight(.medium))
                }
                Spacer()
                Image(systemName: "chevron.forward").accessibilityHidden(true)
            }
        }
        .tint(.primary)
        .accessibilityHint("Shows the profile")
    }
}

#Preview("Loaded") {
    NavigationStack {
        AboutContent(
            state: .loaded(
                CoreInfo(
                    coreVersion: "0.1.0",
                    profiles: [
                        CryptoProfile(
                            id: ProfileID(rawValue: "Pact-Sign-1"),
                            purpose: .signature,
                            status: .candidate
                        )
                    ]
                )
            ),
            onOpenProfile: { _ in },
            onRetry: {}
        )
        .navigationTitle("About Pact")
    }
}

#Preview("Failed") {
    AboutContent(state: .failed(.internalFailure), onOpenProfile: { _ in }, onRetry: {})
}
