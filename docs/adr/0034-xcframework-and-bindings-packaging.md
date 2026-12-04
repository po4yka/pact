<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-034: Module naming and symbol checks in the packaging scripts

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

`tools/packaging/build-xcframework.sh` builds the XCFramework of the Rust core. `tools/packaging/generate-bindings.sh` puts the generated bindings into the layout of the two applications. Xcode 27 rejects two Clang modules with the same name, so the scripts fail the build when a name or a layout is wrong, before the application build does.

## Decision

- The Rust objects and the application use the same minimum iOS version, 27.0 ([PLATFORM-STACK.md §4.1](../PLATFORM-STACK.md)). The script exports it as `IPHONEOS_DEPLOYMENT_TARGET`.
- No other module map of the iOS application declares the module of the Rust core. Build outputs are not searched, because they are copies of the committed files.
- No Swift module of the iOS application has the name of the Rust module: not a package, not a package target, and not a target of the Xcode project.
- Each slice of the XCFramework gets the same header and module map, in a directory with the name of the module. A module map at the root of the headers directory collides with the module map of a second XCFramework.
- Clang looks for the name `module.modulemap` in the headers directory of an XCFramework slice. `generate-bindings.sh` uses this name when it puts the files into the layout of the two applications.
- Each slice MUST export the C functions of the slot transfer (`crates/pact-ffi/src/storage/transfer.rs`). They are private Rust functions with `no_mangle`. A change of the name or of the linkage fails the packaging check, not the first transfer. Mach-O adds a leading `_` to each name. The check runs `nm` with `--no-llvm-bc`, which reads the Mach-O symbol table. The `nm` of Xcode cannot read the LLVM bitcode that rustc also puts in each object.

## Consequences

- A change of the module name, the module map layout, or the minimum iOS version changes the script, [PLATFORM-STACK.md §2](../PLATFORM-STACK.md), and the application in one change.
- A change of the slot transfer functions keeps the export check current.
- A reviewer checks that a new module map or Swift module does not reuse the name of the Rust module.

## Code

- `tools/packaging/build-xcframework.sh`: the deployment target export, the module name checks, the slice layout, and the slot transfer export check.
- `tools/packaging/generate-bindings.sh`: the placement of the module map.
