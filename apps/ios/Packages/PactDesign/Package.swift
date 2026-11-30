// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// Colors, typography, status views, and shared components
// (docs/PLATFORM-STACK.md §4.2). The default actor isolation is `MainActor`
// (docs/PLATFORM-STACK.md §4.3). The compiler settings are those of
// docs/STATIC-ANALYSIS.md §5.2.
let settings: [SwiftSetting] = [
    .defaultIsolation(MainActor.self),
    .treatAllWarnings(as: .error),
    .strictMemorySafety(),
    .enableUpcomingFeature("ExistentialAny"),
    .enableUpcomingFeature("MemberImportVisibility"),
    .enableUpcomingFeature("InternalImportsByDefault"),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

let package = Package(
    name: "PactDesign",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactDesign", targets: ["PactDesign"])
    ],
    targets: [
        .target(name: "PactDesign", swiftSettings: settings),
        .testTarget(
            name: "PactDesignTests",
            dependencies: ["PactDesign"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
