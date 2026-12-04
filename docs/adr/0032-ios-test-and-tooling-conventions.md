<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-032: iOS test and tooling conventions: snapshots, logger lint, and the tools package

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The iOS snapshot tests compare images that two Mac computers render. The SwiftLint logger rule uses a custom regular expression. The tools package has no product. Each has a detail that a later change can break without a visible error.

## Decision

- The snapshot tests use the size and the safe area of the iPhone 18 Pro Max screen in portrait orientation, in points. The component and screen snapshot tests use the same values.
- The snapshot tests use a small perceptual tolerance. It accepts the differences of anti-aliasing between two Mac computers. It does not accept a different layout or a different text.
- The custom SwiftLint rule for `Logger` recognizes a call on a name that ends with `logger` or `Logger`, for example `logger` or `networkLogger` (STATIC-ANALYSIS.md §5.4). SwiftLint compiles a custom regular expression with "dot matches line separators", so the expression excludes the line feed explicitly. Without this, the expression would match across lines.
- `apps/ios/Tools` is the development tools package (STATIC-ANALYSIS.md §5.4). It has no product. It gives the SwiftLint command plugin to `apps/ios/lint.sh`. The plugin is not a build-tool plugin, so a SwiftLint finding does not stop a local build.

## Consequences

- A change of the tolerance needs a review of the images that it now accepts.
- A change of the logger rule MUST keep the explicit line feed exclusion.
- A local build does not fail on a lint finding. The lint script and CI are the gate.

## Code

- `apps/ios/Packages/PactAbout/Tests/PactAboutTests/ScreenSnapshotTests.swift`: the device size and the tolerance.
- `apps/ios/Packages/PactDesign/Tests/PactDesignTests/ComponentSnapshotTests.swift`: the device size and the tolerance.
- `apps/ios/.swiftlint.yml`: the custom logger rule.
- `apps/ios/Tools/Package.swift`: the tools package.
