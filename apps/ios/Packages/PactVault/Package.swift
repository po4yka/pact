// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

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
    name: "PactVault",
    defaultLocalization: "en",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactVault", targets: ["PactVault"])
    ],
    dependencies: [
        .package(path: "../PactCoreFFI"),
        .package(path: "../PactDesign"),
        .package(url: "https://github.com/pointfreeco/swift-snapshot-testing", exact: "1.19.7"),
    ],
    targets: [
        .target(
            name: "PactVault",
            dependencies: ["PactCoreFFI", "PactDesign"],
            resources: [.process("Localizable.xcstrings")],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactVaultTests",
            dependencies: [
                "PactVault",
                "PactCoreFFI",
                .product(name: "SnapshotTesting", package: "swift-snapshot-testing"),
            ],
            exclude: ["__Snapshots__"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
