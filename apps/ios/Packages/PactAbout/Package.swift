// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// The feature that shows the version of the Rust core and its cryptographic
// profiles: the views and the models (docs/PLATFORM-STACK.md §4.2). The
// default actor isolation is `MainActor` (docs/PLATFORM-STACK.md §4.3).
let settings: [SwiftSetting] = [
    .defaultIsolation(MainActor.self),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

let package = Package(
    name: "PactAbout",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactAbout", targets: ["PactAbout"])
    ],
    dependencies: [
        .package(path: "../PactCoreFFI")
    ],
    targets: [
        .target(
            name: "PactAbout",
            dependencies: ["PactCoreFFI"],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactAboutTests",
            dependencies: ["PactAbout", "PactCoreFFI"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
