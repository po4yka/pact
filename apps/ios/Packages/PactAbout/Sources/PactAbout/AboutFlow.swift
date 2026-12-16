// SPDX-License-Identifier: MPL-2.0

import PactCoreFFI
import PactDesign
public import SwiftUI

/// The About flow uses one typed path for the stack and the split view
/// (docs/PLATFORM-STACK.md §4.5).
///
/// The flow reads the Rust core from the environment. Without an injection,
/// the core is the fail-closed default, and each screen shows the
/// unsupported-capability error.
public struct AboutFlow: View {
    @Environment(\.pactCore) private var core
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var profileZoom
    @State private var router = AboutRouter()
    @State private var width: CGFloat?

    /// Creates the flow. It reads the Rust core from the environment.
    public init() {}

    /// The layout adapts to the current width without changing the selected profile.
    public var body: some View {
        layout.onGeometryChange(for: CGFloat.self) {
            $0.size.width
        } action: {
            width = $0
        }
    }

    private var split: Bool {
        sizeClass == .regular && (width ?? .infinity) >= PactLayout.splitMinimumWidth
    }

    @ViewBuilder private var layout: some View {
        @Bindable var router = router
        if split {
            AboutSplitView {
                AboutScreen(core: core, selection: router.selectedProfile) { profileID in
                    withAnimation(PactMotion.spatial.animation(reduceMotion: reduceMotion)) {
                        router.select(profileID)
                    }
                }
            } detail: {
                if let profileID = router.selectedProfile {
                    ProfileScreen(profileID: profileID, core: core)
                        .id(profileID)
                        .transition(.opacity)
                } else {
                    ContentUnavailableView(
                        String(localized: "Select a profile", bundle: .module),
                        systemImage: "list.bullet"
                    )
                }
            }
        } else {
            NavigationStack(path: $router.path) {
                AboutScreen(core: core, zoom: reduceMotion ? nil : profileZoom) { profileID in
                    router.open(.profile(profileID))
                }
                .navigationDestination(for: AboutRoute.self) { route in
                    switch route {
                    case .profile(let profileID):
                        let screen = ProfileScreen(profileID: profileID, core: core)
                        if reduceMotion {
                            screen
                        } else {
                            screen.navigationTransition(.zoom(sourceID: profileID, in: profileZoom))
                        }
                    }
                }
            }
        }
    }
}

extension EnvironmentValues {
    @Entry var isAboutSidebar = false
}

/// Keep the selected row beside its details when the window has space for both. The split view
/// starts with both columns visible: with the automatic visibility, a regular-width window such
/// as an iPhone in landscape opened on the empty detail and hid the About screen.
struct AboutSplitView<Sidebar: View, Detail: View>: View {
    @ViewBuilder let sidebar: () -> Sidebar
    @ViewBuilder let detail: () -> Detail
    @State private var columns = NavigationSplitViewVisibility.all

    var body: some View {
        NavigationSplitView(columnVisibility: $columns) {
            sidebar()
                .environment(\.isAboutSidebar, true)
                .navigationSplitViewColumnWidth(min: 300, ideal: 360)
                .toolbar {
                    ToolbarItem(placement: .principal) {
                        Text("About Pact", bundle: .module)
                            .font(.headline)
                            .foregroundStyle(Color.primary)
                            .accessibilityAddTraits(.isHeader)
                    }
                }
        } detail: {
            detail()
        }
        .navigationSplitViewStyle(.balanced)
    }
}
