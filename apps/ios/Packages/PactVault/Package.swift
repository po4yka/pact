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
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactVault", targets: ["PactVault"])
    ],
    dependencies: [
        .package(path: "../PactCoreFFI")
    ],
    targets: [
        .target(
            name: "PactVault",
            dependencies: ["PactCoreFFI"],
            swiftSettings: settings
        ),
        .testTarget(
            name: "PactVaultTests",
            dependencies: ["PactVault", "PactCoreFFI"],
            swiftSettings: settings
        ),
    ],
    swiftLanguageModes: [.v6]
)
