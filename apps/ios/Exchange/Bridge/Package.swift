// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

let package = Package(
    name: "ExchangeBindings",
    platforms: [.iOS("26.0")],
    products: [.library(name: "ExchangeBindings", targets: ["ExchangeBindings", "PactPlatform"])],
    targets: [
        .binaryTarget(name: "ExchangeRust", path: "build/ExchangeRust.xcframework"),
        .target(
            name: "PactCoreBindings",
            dependencies: ["ExchangeRust"],
            path: "build/PactCoreBindings",
            swiftSettings: [
                .treatAllWarnings(as: .error), .strictMemorySafety(),
                .treatWarning("StrictMemorySafety", as: .warning),
            ]
        ),
        .target(
            name: "PactCoreFFI",
            dependencies: ["PactCoreBindings"],
            path: "build/PactCoreFFI",
            swiftSettings: [
                .define("PACT_EXCHANGE"), .strictMemorySafety(), .treatAllWarnings(as: .error),
            ]
        ),
        .target(
            name: "PactPlatform",
            dependencies: ["PactCoreFFI", "PactPosix"],
            path: "build/PactPlatform",
            swiftSettings: [
                .define("PACT_EXCHANGE"), .strictMemorySafety(), .treatAllWarnings(as: .error),
            ]
        ),
        .systemLibrary(name: "PactPosix", path: "build/PactPosix"),
        .target(
            name: "ExchangeBindings",
            dependencies: ["ExchangeRust", "PactCoreBindings"],
            path: "build/Swift",
            swiftSettings: [
                .treatAllWarnings(as: .error),
                .strictMemorySafety(),
                .treatWarning("StrictMemorySafety", as: .warning),
            ]
        ),
    ],
    swiftLanguageModes: [.v6]
)
