// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// The native adapters of the iOS application (docs/PLATFORM-STACK.md §4.2).
//
// The default actor isolation is `nonisolated`: the adapters call the system
// frameworks from other executors (docs/PLATFORM-STACK.md §4.3).
// The compiler settings of docs/STATIC-ANALYSIS.md §5.2 and the concurrency
// settings of docs/PLATFORM-STACK.md §4.3.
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
            dependencies: ["PactCoreFFI"],
            swiftSettings: strictSettings
        ),
        .testTarget(
            name: "PactPlatformTests",
            dependencies: ["PactPlatform", "PactCoreFFI"],
            swiftSettings: strictSettings
        ),
    ],
    swiftLanguageModes: [.v6]
)
