// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// The feature that shows the version of the Rust core and its cryptographic
// profiles: the views and the models (docs/PLATFORM-STACK.md §4.2). The
// default actor isolation is `MainActor` (docs/PLATFORM-STACK.md §4.3). The compiler settings are those of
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
    name: "PactAbout",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactAbout", targets: ["PactAbout"])
    ],
    dependencies: [
        .package(path: "../PactCoreFFI"),
        // The snapshot tests only (docs/PLATFORM-STACK.md §4.9). No product of
        // the application links it.
        .package(url: "https://github.com/pointfreeco/swift-snapshot-testing", exact: "1.19.7"),
    ],
    targets: [
        .target(
            name: "PactAbout",
            dependencies: ["PactCoreFFI"],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactAboutTests",
            dependencies: [
                "PactAbout",
                "PactCoreFFI",
                .product(name: "SnapshotTesting", package: "swift-snapshot-testing"),
            ],
            exclude: ["__Snapshots__"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
