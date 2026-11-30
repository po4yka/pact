// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// The native adapters of the iOS application (docs/PLATFORM-STACK.md §4.2).
//
// The default actor isolation is `nonisolated`: the adapters call the system
// frameworks from other executors (docs/PLATFORM-STACK.md §4.3).
let package = Package(
    name: "PactPlatform",
    platforms: [.iOS("27.0")],
    products: [
        .library(name: "PactPlatform", targets: ["PactPlatform"])
    ],
    targets: [
        .target(
            name: "PactPlatform",
            swiftSettings: [
                .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
                .enableUpcomingFeature("InferIsolatedConformances"),
            ]
        )
    ],
    swiftLanguageModes: [.v6]
)
