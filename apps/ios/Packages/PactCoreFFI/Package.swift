// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

let baseSettings: [SwiftSetting] = [
    .treatAllWarnings(as: .error),
    .strictMemorySafety(),
    .enableUpcomingFeature("MemberImportVisibility"),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]
let strictSettings: [SwiftSetting] =
    baseSettings + [
        .enableUpcomingFeature("ExistentialAny"),
        .enableUpcomingFeature("InternalImportsByDefault"),
    ]

let generatedSettings: [SwiftSetting] =
    baseSettings + [.treatWarning("StrictMemorySafety", as: .warning)]

let package = Package(
    name: "PactCoreFFI",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactCoreFFI", targets: ["PactCoreFFI"])
    ],
    targets: [
        .binaryTarget(
            name: "PactCoreRust",
            path: "Artifacts/PactCoreRust.xcframework"
        ),
        .target(
            name: "PactCoreBindings",
            dependencies: ["PactCoreRust"],
            swiftSettings: generatedSettings
        ),
        .target(
            name: "PactCoreFFI",
            dependencies: ["PactCoreBindings"],
            swiftSettings: strictSettings
        ),
        .testTarget(
            name: "PactCoreFFITests",
            dependencies: ["PactCoreFFI", "PactCoreBindings"],
            swiftSettings: strictSettings
        ),
    ],
    swiftLanguageModes: [.v6]
)
