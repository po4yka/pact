<!-- SPDX-License-Identifier: MPL-2.0 -->

# Tools

Build and verification tools of the repository (`docs/ARCHITECTURE.md` §4.5).

| Path | Purpose |
| --- | --- |
| `packaging/` | Generation of the UniFFI bindings and packaging of the Rust core for the two applications |
| `compatibility/` | Checks of the compatibility between versions and between platforms |
| `fuzz.sh` | Runs each cargo-fuzz target for a fixed time (`docs/STATIC-ANALYSIS.md` §3.6): `tools/fuzz.sh <seconds per target>`. It needs the pinned nightly toolchain and cargo-fuzz 0.13.2. `PACT_FUZZ_TOOLCHAIN` selects a different installed toolchain name. The `rust-fuzz-smoke` CI job runs a short run on each pull request, and the scheduled `fuzz` job runs a long one |
| [Release artifacts](check_release_artifacts.py) | Inspect the Android APK and AAB or iOS bundle for the expected core and known trial and test markers. See [packaging](packaging/README.md#release-products). |
| [Xcode results](ios_results.py) | Check test bundles and compare test identities across sanitizer configurations. |
| [Workspace dependencies](workspace_dependencies.py) | Apply the root dependency policy to the separate Stage B and fuzz workspaces. Each workspace has its own lock file and vet store. |
| [Comments](check_comments.py) | Check source comments against the [comment policy](../docs/STATIC-ANALYSIS.md#67-comments) and the existing budget. |
| [Mobile readiness](test_mobile_readiness.py) | Check consistency between the mobile reports, profile registry and lifecycle cases. |
| `check_size.py` | The file length check of `docs/STATIC-ANALYSIS.md` §8.2 for Rust, Kotlin, and Swift. `test_check_size.py` has its unit tests |
| `check_release_features.py` | Checks the [release graph](../docs/RELEASE-READINESS.md#verify-the-current-release-boundary) of `pact-ffi`. Rejects `test-` features, the `trial` feature and the packages `pact-trial` and `hpke`. See `test_check_release_features.py` |
| `android_sarif.py` | Sets paths relative to the repository in a copy of the Android Lint report for GitHub code scanning |
| `test_ios_entitlements.py` | The check of `docs/ARCHITECTURE.md` §13.4: the entitlements file of the iOS application sets the default Data Protection class to Complete, and each configuration of the application target uses that file |
| `test_ios_info_plist.py` | Checks the Debug and Release Info.plist inputs against Swift source patterns. Checks purpose strings and their translations, exported types and the registration of incoming capsule and invitation files (`docs/PLATFORM-STACK.md` §4.10) |
| `check_enhanced_security.py` | The Enhanced Security check of `docs/STATIC-ANALYSIS.md` §5.6: the entitlements of the iOS application and its build settings. `apps/ios/check-enhanced-security.sh` runs it. `test_check_enhanced_security.py` has its unit tests |
| `keymint.py` | Runs the Android enrollment probe on a physical test device and writes a JSON report. See [ARCHITECTURE §17.4.1](../docs/ARCHITECTURE.md#1741-android-biometric-enrollment-and-the-vault-wrapping-key) for the operator steps and the separate vault check. |
| `check.py` | Runs the checks of each area that a change touches, from the same list as the workflows: `python3 tools/check.py [--list] [--area <name>] [--slow] [--all]`. `test_check.py` fails when the list and the workflows differ |
| `check_claims.py` | The Claims rule of `docs/INVARIANTS.md`: no absolute security claim in a string resource or in a string literal of the app sources. `test_check_claims.py` has its unit tests |
| `check_pins.py` | An exact version (`=x.y.z`) for each Cargo dependency. If `.claude/settings.json` gets a skill marketplace again, a full commit SHA for it. `test_check_pins.py` has its unit tests |

## Select checks

Run these commands from the repository root. The runner compares the worktree with the merge base of HEAD and local `main`. It also includes untracked files that Git does not ignore.

| Command | Scope |
| --- | --- |
| `python3 tools/check.py --list` | Show selected areas, working directories and commands. This does not run them. |
| `python3 tools/check.py` | Run repository checks and the default checks for all affected areas. |
| `python3 tools/check.py --base origin/main --list` | Inspect selection against the remote tracking branch after a fetch. |
| `python3 tools/check.py --area repo` | Run only repository checks, including spelling and local Markdown links and anchors. |
| `python3 tools/check.py --all --slow --list` | Show the full plan. Entries marked `ci-only` cannot run through the local runner. |

[Selection](check.py) uses path prefixes. A README under `apps/ios/` or `apps/android/` selects that platform. Changes under `protocol/` or `crates/` select Rust. The packaging directory selects Rust and iOS. The repository checks run with every selection. Use the [platform instructions](../docs/README.md#build-and-check) before running the full plan. A local check cannot certify the [hardware cases](../docs/DEVICE-TEST-PLAN.md).

## Toolchain

- Rust: `rust-toolchain.toml` pins the toolchain, and `Cargo.lock` pins each crate. The supply-chain tools are cargo-deny 0.22.3, cargo-vet 0.10.5, cargo-shear 1.14.1, and cargo-fuzz 0.13.2: `cargo install --locked --version <version> <tool>`. Miri and cargo-fuzz use the pinned nightly of `tools/check.py` (`NIGHTLY`) with the `miri` and `rust-src` components.
- Repository checks: REUSE 6.3.0, typos 1.52.2, lychee 0.24.2, actionlint 1.7.12, and zizmor 1.33.1. Without a local `reuse`, `uvx --from 'reuse[charset-normalizer]==6.3.0' reuse lint` gives the same check, and `check.py` runs it when `uvx` is installed.
- Go 1.27.4 runs the reference exchanges in `tools/compatibility/` (`python3 tools/check.py --slow`).
- Python: the scripts in `tools/` need Python 3.11 or later, because `check_pins.py` reads TOML with `tomllib`. The hooks in `.claude/hooks/` need Python 3.9 or later.
- `lefthook.yml` has optional git hooks for these checks. `lefthook install` turns them on for each worktree of the repository.
