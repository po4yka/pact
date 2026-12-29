// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

let strictSettings: [SwiftSetting] = [
    .treatAllWarnings(as: .error),
    .strictMemorySafety(),
    .enableUpcomingFeature("ExistentialAny"),
    .enableUpcomingFeature("MemberImportVisibility"),
    .enableUpcomingFeature("InternalImportsByDefault"),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

let package = Package(
    name: "PactPlatform",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactPlatform", targets: ["PactPlatform"])
    ],
    dependencies: [
        .package(path: "../PactCoreFFI")
    ],
    targets: [
        .target(
            name: "PactPlatform",
            dependencies: ["PactCoreFFI", "PactPosix"],
            swiftSettings: strictSettings
        ),
        .systemLibrary(name: "PactPosix"),
        .testTarget(
            name: "PactPlatformTests",
            dependencies: ["PactPlatform", "PactCoreFFI"],
            swiftSettings: strictSettings
        ),
    ],
    swiftLanguageModes: [.v6]
)
