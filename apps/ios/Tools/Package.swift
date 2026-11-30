// swift-tools-version: 6.2
// SPDX-License-Identifier: MPL-2.0

import PackageDescription

// The development tools of the iOS application (docs/STATIC-ANALYSIS.md
// §5.4). The package has no product. It gives the SwiftLint command plugin to
// `apps/ios/lint.sh`. The plugin is not a build-tool plugin, so a SwiftLint
// finding does not stop a local build.
let package = Package(
    name: "PactTools",
    dependencies: [
        .package(url: "https://github.com/SimplyDanny/SwiftLintPlugins", exact: "0.65.1")
    ],
    targets: []
)
