<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact for iOS

The native iOS application: SwiftUI and the Rust core through UniFFI. `docs/PLATFORM-STACK.md` §4 selects each framework, tool, and version. The commands to build, test, and format are in `AGENTS.md`, section "Verification".

Run `tools/packaging/build-xcframework.sh` before the first build. The package `PactCoreFFI` needs the XCFramework that this script creates.

## Structure

| Package or target | Content |
| --- | --- |
| `Pact` (application target) | `PactApp`, the composition root, and the top-level navigation. `Pact/` is a synchronized folder |
| `PactTests` | Tests that run inside the application, also the Keychain tests. `PACT_KEYCHAIN_PROMPT_TESTS=1` (as `TEST_RUNNER_PACT_KEYCHAIN_PROMPT_TESTS=1` for `xcodebuild`) also runs the tests that open an item |
| `Packages/PactCoreFFI` | The binary target `PactCoreRust` (the XCFramework), the target `PactCoreBindings` (the generated UniFFI Swift file), and the product `PactCoreFFI` (the hand-written `Sendable` wrapper) |
| `Packages/PactPlatform` | The native adapters: `KeychainSecureStorage`. Its Keychain tests are in `PactTests`, because the Keychain needs a host application |
| `Packages/PactDesign` | The fixed status colors and the privacy cover, which hides the content when the scene is not active or when the screen is captured |
| `Packages/PactAbout` | The views and the models that show the version of the Rust core and its cryptographic profiles |

The project uses no project generator. `Pact.xcodeproj` is a plain Xcode project.

## Language settings

- Swift 6 language mode with complete strict concurrency checking, and approachable concurrency in each target.
- The default actor isolation is `MainActor` in the application target, `PactDesign`, and `PactAbout`. It is `nonisolated` in `PactCoreFFI` and `PactPlatform`.

## Rules

- A view shows the immutable values of `PactCoreFFI`. It takes no protocol or trust decision (`AGENTS.md`, invariant 1).
- `RustPactCore.swift` is the only hand-written source of a product that imports `PactCoreBindings`. The tests of the wrapper also import it.
- A route contains only opaque identifiers, and the application stores no navigation path (`docs/PLATFORM-STACK.md` §4.5).
- The application targets iPhone only at this time. `docs/PLATFORM-STACK.md` §4.5 requires a `NavigationSplitView` root on iPad, and the skeleton has one flow with a `NavigationStack`. Add iPad to `TARGETED_DEVICE_FAMILY` together with the split-view root.
- A service with a protocol type goes into the environment through an `@Entry` key. Its default value fails closed (`docs/PLATFORM-STACK.md` §4.6).
