<!-- SPDX-License-Identifier: MPL-2.0 -->

# Tools

Build and verification tools of the repository (`docs/ARCHITECTURE.md` §4.5).

| Path | Purpose |
| --- | --- |
| [packaging/](packaging/README.md) | Generates the UniFFI bindings and packages the Rust core for the two applications |
| [compatibility/](compatibility/README.md) | Checks the compatibility between versions and between platforms |
| [check.py](check.py) | Runs the checks of each area that a change touches, from the same list as the workflows. `test_check.py` fails when the list and the workflows differ. See [Select checks](#select-checks) |

### Repository checks

| Script | What it checks |
| --- | --- |
| [check_claims.py](check_claims.py) | The Claims rule of `docs/INVARIANTS.md`: no absolute security claim in a string resource or in a string literal of the app sources. The banned words of each language are in `languages.json` |
| [check_comments.py](check_comments.py) | Source comments against the [comment policy](../docs/STATIC-ANALYSIS.md#67-comments) and the budget in `comment_budget.json` |
| [check_pins.py](check_pins.py) | An exact version (`=x.y.z`) for each Cargo dependency. If `.claude/settings.json` gets a skill marketplace again, a full commit SHA for it |
| [check_size.py](check_size.py) | The file length rule of `docs/STATIC-ANALYSIS.md` §8.2 for Rust, Kotlin and Swift |
| [workspace_dependencies.py](workspace_dependencies.py) | The root dependency policy in the separate Stage B and fuzz workspaces. Each workspace has its own lock file and vet store |

### Release checks

| Script | What it checks |
| --- | --- |
| [check_release_features.py](check_release_features.py) | The [release graph](../docs/RELEASE-READINESS.md#verify-the-current-release-boundary) of `pact-ffi`. It rejects `test-` features, the `trial` feature and the packages `pact-trial` and `hpke` |
| [check_release_artifacts.py](check_release_artifacts.py) | The Android APK and AAB or the iOS bundle: the expected core, and known trial and test markers. See [packaging](packaging/README.md#release-products) |
| [check_enhanced_security.py](check_enhanced_security.py) | The Enhanced Security rule of `docs/STATIC-ANALYSIS.md` §5.6: the entitlements of the iOS application and its build settings. `apps/ios/check-enhanced-security.sh` runs it |

### Checks of the two applications

These files are Python unit tests. The `tools tests` check of the repo area runs them together with the unit tests of the scripts.

| Test | What it checks |
| --- | --- |
| [test_mobile_localization.py](test_mobile_localization.py) | Each language of `languages.json` is complete in both applications |
| [test_right_to_left_direction.py](test_right_to_left_direction.py) | An Arabic or Hebrew text keeps its direction and the order of the values in it |
| [test_mobile_readiness.py](test_mobile_readiness.py) | The mobile build reports, the profile registry, the lifecycle cases, the roadmap and the release checklist agree |
| [test_mobile_motion.py](test_mobile_motion.py) | The animations use the shared motion tokens |
| [test_mobile_disc.py](test_mobile_disc.py) | The seal is the same in the icons, the system surfaces and the native views |
| [test_mobile_exchange.py](test_mobile_exchange.py) | The [trial file relay](compatibility/README.md#trial-file-relay-without-phones) rejects physical targets and incomplete test runs |
| [test_ios_entitlements.py](test_ios_entitlements.py) | The entitlements set the default Data Protection class to Complete, and each configuration uses that file (`docs/ARCHITECTURE.md` §13.4) |
| [test_ios_info_plist.py](test_ios_info_plist.py) | The Debug and Release Info.plist inputs agree with the Swift sources: purpose strings, exported types and incoming files (`docs/PLATFORM-STACK.md` §4.10) |
| [test_ios_store_compliance.py](test_ios_store_compliance.py) | Both iOS privacy manifests declare the disk space reason, and each app configuration declares the export compliance key (`docs/ARCHITECTURE.md` §16.8) |

### Other tools

| Script | Purpose |
| --- | --- |
| [fuzz.sh](fuzz.sh) | Runs each cargo-fuzz target for a fixed time (`docs/STATIC-ANALYSIS.md` §3.6): `tools/fuzz.sh <seconds per target>`. It needs the pinned nightly toolchain and cargo-fuzz 0.13.2. `PACT_FUZZ_TOOLCHAIN` selects a different installed toolchain name. The `rust-fuzz-smoke` CI job runs a short run on each pull request, and the scheduled `fuzz` job runs a long one |
| [merge_xcstrings.py](merge_xcstrings.py) | Resolves the conflicts of iOS string catalogs by key and by language after `git rebase origin/main`. See [DESIGN.md §6.1](../docs/DESIGN.md#61-languages-and-formats) |
| [ios_results.py](ios_results.py) | Checks Xcode test bundles and compares the test identities of the sanitizer configurations |
| [android_foldables.py](android_foldables.py) | Runs the [Fold and Flip checks](../apps/android/README.md#foldable-screens) with the debug APKs and a temporary Android 37 emulator |
| [android_sarif.py](android_sarif.py) | Prepares the Android Lint and detekt reports for GitHub code scanning. It sets paths relative to the repository in a copy of each report |
| [keymint.py](keymint.py) | Runs the Android enrollment probe on a physical test device and writes a JSON report. See [ARCHITECTURE §17.4.1](../docs/ARCHITECTURE.md#1741-android-biometric-enrollment-and-the-vault-wrapping-key) for the operator steps and the separate vault check |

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
- Repository checks: REUSE 6.3.0, typos 1.53.0, lychee 0.24.2, actionlint 1.7.12, and zizmor 1.33.1. Without a local `reuse`, `uvx --from 'reuse[charset-normalizer]==6.3.0' reuse lint` gives the same check, and `check.py` runs it when `uvx` is installed.
- Go 1.27.5 runs the reference exchanges in `tools/compatibility/` (`python3 tools/check.py --slow`).
- Python: the scripts in `tools/` need Python 3.11 or later, because `check_pins.py` reads TOML with `tomllib`. The hooks in `.claude/hooks/` need Python 3.9 or later.
- `lefthook.yml` has optional git hooks for these checks. `lefthook install` turns them on for each worktree of the repository.
