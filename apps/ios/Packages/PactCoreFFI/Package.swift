// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// The Rust core for Swift (docs/PLATFORM-STACK.md §4.2).
//
// - `PactCoreRust` is the XCFramework with the Rust static library and the C
//   header. `tools/packaging/build-xcframework.sh` builds it. It is not in
//   the repository.
// - `PactCoreBindings` is the generated UniFFI Swift file.
//   `tools/packaging/generate-bindings.sh` writes it. No other package
//   imports it.
// - `PactCoreFFI` is the hand-written wrapper. It is the only product.
//
// The default actor isolation of each target is `nonisolated`: they call
// Rust from other executors. Approachable concurrency is on for each target
// (docs/PLATFORM-STACK.md §4.3).
let approachableConcurrency: [SwiftSetting] = [
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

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
            swiftSettings: approachableConcurrency
        ),
        .target(
            name: "PactCoreFFI",
            dependencies: ["PactCoreBindings"],
            swiftSettings: approachableConcurrency
        ),
        .testTarget(
            name: "PactCoreFFITests",
            dependencies: ["PactCoreFFI", "PactCoreBindings"],
            swiftSettings: approachableConcurrency
        ),
    ],
    swiftLanguageModes: [.v6]
)
