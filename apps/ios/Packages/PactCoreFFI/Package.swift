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
// Rust from other executors (docs/PLATFORM-STACK.md §4.3).
// The compiler settings of docs/STATIC-ANALYSIS.md §5.2 and the concurrency
// settings of docs/PLATFORM-STACK.md §4.3.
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

// The generated target has two exceptions (docs/STATIC-ANALYSIS.md §5.2):
// - The generated file uses unsafe pointers without the `unsafe` marker, so
//   the diagnostic group `StrictMemorySafety` stays a warning. The later
//   setting wins, so the order is important.
// - The generated file exposes the types of its C module in public API, so it
//   does not compile with `InternalImportsByDefault`. The feature stays off in
//   this target only.
// - The generated file names the protocol of a foreign trait
//   (`SecureStorageProvider`) without `any`, so it does not compile with
//   `ExistentialAny`. The feature stays off in this target only.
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
