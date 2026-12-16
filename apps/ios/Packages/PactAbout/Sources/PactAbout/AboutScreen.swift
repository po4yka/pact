// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import SwiftUI

struct AboutScreen: View {
    let core: any PactCore
    /// The flow owns the model, so the loaded profiles stay when the layout changes.
    @Binding var model: AboutModel?
    var selection: ProfileID?
    var zoom: Namespace.ID?
    let onOpenProfile: (ProfileID) -> Void

    @State private var attempt = 0

    var body: some View {
        AboutContent(
            state: model?.state ?? .loading,
            selection: selection,
            zoom: zoom,
            onOpenProfile: onOpenProfile,
            onRetry: { attempt += 1 }
        )
        .navigationTitle(String(localized: "About Pact", bundle: .module))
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
    @Environment(\.isAboutSidebar) private var isSidebar

    let state: AboutModel.State
    var selection: ProfileID?
    var zoom: Namespace.ID?
    let onOpenProfile: (ProfileID) -> Void
    let onRetry: () -> Void

    var body: some View {
        switch state {
        case .loading:
            ProgressView(String(localized: "Loading", bundle: .module))
        case .loaded(let info):
            if isSidebar {
                loaded(info, compact: false, narrow: false)
            } else {
                GeometryReader { viewport in
                    let narrow = viewport.size.width < 420
                    loaded(info, compact: narrow || viewport.size.height < 740, narrow: narrow)
                        .navigationBarTitleDisplayMode(narrow ? .inline : .automatic)
                }
            }
        case .failed(let error):
            ContentUnavailableView {
                Label(
                    String(localized: "Pact cannot show this data", bundle: .module),
                    systemImage: "exclamationmark.triangle"
                )
            } description: {
                Text(error.message, bundle: .module)
            } actions: {
                Button(String(localized: "Try again", bundle: .module), action: onRetry)
            }
        }
    }

    private func loaded(_ info: CoreInfo, compact: Bool, narrow: Bool) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: compact ? 12 : 24) {
                AboutDisc(size: narrow ? 112 : 144)
                VStack(alignment: .leading, spacing: 0) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Cryptographic profiles", bundle: .module)
                            .font(.headline)
                            .accessibilityAddTraits(.isHeader)
                        Text("These profile formats are under review.", bundle: .module)
                            .font(.callout)
                    }
                    .padding(.horizontal)
                    .padding(.vertical, compact ? 8 : nil)
                    ForEach(info.profiles) { profile in
                        Divider().padding(.leading)
                        let row = ProfileRow(
                            profile: profile,
                            selected: profile.id == selection,
                            compact: compact
                        ) {
                            onOpenProfile(profile.id)
                        }
                        if let zoom {
                            row.matchedTransitionSource(id: profile.id, in: zoom)
                        } else {
                            row
                        }
                    }
                }
                .background(Color(uiColor: .secondarySystemGroupedBackground))
                .clipShape(.rect(cornerRadius: 24))
                technicalDetails(info.coreVersion, compact: compact)
            }
            .frame(maxWidth: 640, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.vertical, compact ? 8 : 16)
            .frame(maxWidth: .infinity)
        }
        .background(Color(uiColor: .systemGroupedBackground))
    }

    private func technicalDetails(_ version: String, compact: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Technical details", bundle: .module)
                .font(.headline)
                .accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 4) {
                Text("Version of the Rust core", bundle: .module)
                Text(verbatim: version).font(.callout.monospaced())
            }
            .fixedSize(horizontal: false, vertical: true)
            .accessibilityElement(children: .combine)
            .accessibilityLabel(
                String(localized: "Version of the Rust core, \(version)", bundle: .module)
            )
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal)
        .padding(.vertical, compact ? 8 : nil)
        .background(
            Color(uiColor: .secondarySystemGroupedBackground),
            in: .rect(cornerRadius: 24)
        )
    }
}

private struct ProfileRow: View {
    let profile: CryptoProfile
    let selected: Bool
    let compact: Bool
    let onOpen: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(profile.purpose.label, bundle: .module)
                        .font(.headline)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(profile.status.usage, bundle: .module)
                        .font(.callout)
                        .fixedSize(horizontal: false, vertical: true)
                    Text(verbatim: profile.id.rawValue)
                        .font(.subheadline.monospaced())
                        .foregroundStyle(Color.primary.opacity(0.75))
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .multilineTextAlignment(.leading)
                Image(systemName: "chevron.forward")
                    .foregroundStyle(Color.primary)
                    .accessibilityHidden(true)
            }
            .padding(.horizontal)
            .padding(.vertical, compact ? 8 : 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .background(selected ? Color.primary.opacity(0.1) : Color.clear)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityLabel(spokenLabel)
        .accessibilityHint(String(localized: "Shows the profile", bundle: .module))
    }

    private var spokenLabel: Text {
        let purpose = Text(profile.purpose.label, bundle: .module)
        let identifier = Text(verbatim: profile.id.rawValue)
        switch profile.status {
        case .candidate: return Text("\(purpose), Not used here, \(identifier)", bundle: .module)
        case .implementedCandidate:
            return Text("\(purpose), Used here, \(identifier)", bundle: .module)
        }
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
        .navigationTitle(String(localized: "About Pact", bundle: .module))
    }
}

#Preview("Failed") {
    AboutContent(state: .failed(.internalFailure), onOpenProfile: { _ in }, onRetry: {})
}
