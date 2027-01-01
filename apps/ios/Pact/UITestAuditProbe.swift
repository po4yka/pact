// SPDX-License-Identifier: MPL-2.0

import SwiftUI

#if DEBUG
    /// The layouts of the probe screen for the negative tests of the audit helper.
    nonisolated enum UITestAuditProbeLayout: String, Sendable {
        /// A list below a navigation bar, with a sheet.
        case list
        /// A text that stays below the navigation bar, on a page that does not scroll.
        case pinned
        /// Two texts below the navigation bar: one in the band of its scroll edge effect, and
        /// one just below the band.
        case band
        /// Two texts on a page with a pinned button: one behind the button, and one that is
        /// behind it only after the page moves.
        case pinnedButton

        static let launchArgument = "-PactUITestAuditProbe"

        static func layout(arguments: [String]) -> UITestAuditProbeLayout? {
            guard arguments.contains(UITestFakeCore.launchArgument),
                let index = arguments.firstIndex(of: launchArgument),
                arguments.indices.contains(index + 1)
            else { return nil }
            return UITestAuditProbeLayout(rawValue: arguments[index + 1])
        }
    }

    /// A screen for the negative tests of the audit helper. Each element with a
    /// pale color has a real low contrast, so the audit must report it. The
    /// probe button also has a fixed font size, which the Dynamic Type check
    /// must report. The
    /// tests prove that no exclusion of the helper hides an issue of an element
    /// that the user can see.
    struct UITestAuditProbe: View {
        let layout: UITestAuditProbeLayout
        @State private var showsSheet = false
        private let pale = Color(white: 0.85)

        var body: some View {
            NavigationStack {
                content
                    .navigationTitle(Text(verbatim: "Audit probe"))
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .primaryAction) {
                            Button(action: {}) { Text(verbatim: "Probe") }
                        }
                    }
            }
            .toolbarVisibility(.hidden, for: .tabBar)
        }

        @ViewBuilder private var content: some View {
            switch layout {
            case .list:
                List {
                    Button(action: {}) {
                        Text(verbatim: "Probe")
                            .font(.system(size: 17))
                            .foregroundStyle(pale)
                    }
                    .accessibilityIdentifier("probe.button")
                    Text(verbatim: "Pale text")
                        .foregroundStyle(pale)
                        .accessibilityIdentifier("probe.text")
                    Button(action: { showsSheet = true }) {
                        Text(verbatim: "Open the sheet")
                    }
                    .accessibilityIdentifier("probe.open")
                }
                .sheet(isPresented: $showsSheet) {
                    NavigationStack {
                        List {
                            Text(verbatim: "Pale sheet text")
                                .foregroundStyle(pale)
                                .accessibilityIdentifier("probe.sheetText")
                        }
                        .navigationTitle(Text(verbatim: "Probe sheet"))
                        .navigationBarTitleDisplayMode(.inline)
                    }
                }
            case .pinned:
                VStack(alignment: .leading) {
                    Text(verbatim: "Pinned pale text")
                        .accessibilityIdentifier("probe.twin")
                        .offset(y: 300)
                    Text(verbatim: "Pinned pale text")
                        .foregroundStyle(pale)
                        .accessibilityIdentifier("probe.pinned")
                    Spacer()
                }
                .padding(.top, 50)
                .padding(.horizontal, 20)
                .frame(maxWidth: .infinity, alignment: .leading)
                .ignoresSafeArea(edges: .top)
            case .band:
                HStack(alignment: .top) {
                    Text(verbatim: "Pale text in the band")
                        .accessibilityIdentifier("probe.inBand")
                        .padding(.top, 15)
                    Text(verbatim: "Pale text below the band")
                        .accessibilityIdentifier("probe.belowBand")
                        .padding(.top, 17)
                }
                .foregroundStyle(pale)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            case .pinnedButton:
                pageWithPinnedButton
            }
        }

        private var pageWithPinnedButton: some View {
            GeometryReader { page in
                ScrollView {
                    VStack(alignment: .leading, spacing: 180) {
                        Text(verbatim: "Pale text behind the button")
                        Text(verbatim: "Pale text below the screen")
                    }
                    .foregroundStyle(pale)
                    .padding(.top, page.size.height - 10)
                    .padding(.bottom, 400)
                    .frame(maxWidth: .infinity)
                }
            }
            .safeAreaInset(edge: .bottom) {
                Button(action: {}) {
                    Text(verbatim: "Probe")
                        .frame(maxWidth: .infinity, minHeight: 120)
                        .background(Color(uiColor: .systemBackground))
                }
                .accessibilityIdentifier("inbox.endSession")
            }
        }
    }
#endif
