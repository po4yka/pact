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
    name: "PactDesign",
    defaultLocalization: "en",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactDesign", targets: ["PactDesign"])
    ],
    dependencies: [
        .package(url: "https://github.com/pointfreeco/swift-snapshot-testing", exact: "1.19.7")
    ],
    targets: [
        .target(
            name: "PactDesign",
            resources: [.process("Localizable.xcstrings"), .process("Mark.xcassets")],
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
