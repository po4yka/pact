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
        /// The bindings of the trial path (ADR-038). The generated file
        /// compiles only in a debug build with the trial XCFramework.
        .target(
            name: "PactTrialBindings",
            dependencies: ["PactCoreRust"],
            swiftSettings: generatedSettings
        ),
        .target(
            name: "PactCoreFFI",
            dependencies: ["PactCoreBindings", "PactTrialBindings"],
            swiftSettings: strictSettings
        ),
        .testTarget(
            name: "PactCoreFFITests",
            dependencies: ["PactCoreFFI", "PactCoreBindings", "PactTrialBindings"],
            swiftSettings: strictSettings
        ),
    ],
    swiftLanguageModes: [.v6]
)
