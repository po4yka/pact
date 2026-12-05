// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

let package = Package(
    name: "ExchangeBindings",
    platforms: [.iOS("27.0")],
    products: [.library(name: "ExchangeBindings", targets: ["ExchangeBindings"])],
    targets: [
        .binaryTarget(name: "ExchangeRust", path: "build/ExchangeRust.xcframework"),
        .target(
            name: "ExchangeBindings",
            dependencies: ["ExchangeRust"],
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
