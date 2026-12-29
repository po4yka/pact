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
    name: "PactRequests",
    defaultLocalization: "en",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactRequests", targets: ["PactRequests"]),
        .library(name: "PactHandover", targets: ["PactHandover"]),
    ],
    dependencies: [
        .package(path: "../PactCoreFFI"),
        .package(path: "../PactDesign"),
        .package(url: "https://github.com/pointfreeco/swift-snapshot-testing", exact: "1.19.7"),
    ],
    targets: [
        .target(name: "PactHandover", swiftSettings: settings),
        .target(
            name: "PactRequests",
            dependencies: ["PactHandover", "PactCoreFFI", "PactDesign"],
            resources: [.process("Localizable.xcstrings")],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactRequestsTests",
            dependencies: [
                "PactRequests",
                "PactHandover",
                "PactCoreFFI",
                .product(name: "SnapshotTesting", package: "swift-snapshot-testing"),
            ],
            exclude: ["__Snapshots__"],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactHandoverTests",
            dependencies: ["PactHandover"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
