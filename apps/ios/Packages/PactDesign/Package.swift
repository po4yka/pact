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
    // The development language. The first version has English only
    // (docs/DESIGN.md §6.1).
    defaultLocalization: "en",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactDesign", targets: ["PactDesign"])
    ],
    dependencies: [
        // The snapshot tests only (docs/PLATFORM-STACK.md §4.9). No product of
        // the application links it.
        .package(url: "https://github.com/pointfreeco/swift-snapshot-testing", exact: "1.19.7")
    ],
    targets: [
        .target(
            name: "PactDesign",
            resources: [.process("Localizable.xcstrings")],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactDesignTests",
            dependencies: [
                "PactDesign",
                .product(name: "SnapshotTesting", package: "swift-snapshot-testing"),
            ],
            exclude: ["__Snapshots__"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
