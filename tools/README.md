<!-- SPDX-License-Identifier: MPL-2.0 -->

# Tools

Build and verification tools of the repository (`docs/ARCHITECTURE.md` §4.5).

| Path | Purpose |
| --- | --- |
| `packaging/` | Generation of the UniFFI bindings and packaging of the Rust core for the two applications |
| `compatibility/` | Checks of the compatibility between versions and between platforms |
| `fuzz.sh` | Runs each cargo-fuzz target for a fixed time (`docs/STATIC-ANALYSIS.md` §3.6): `tools/fuzz.sh <seconds per target>`. It needs the pinned nightly toolchain and cargo-fuzz 0.13.2. `PACT_FUZZ_TOOLCHAIN` selects a different installed toolchain name. The `rust-fuzz-smoke` CI job runs a short run on each pull request, and the scheduled `fuzz` job runs a long one |
| `check_size.py` | The file length check of `docs/STATIC-ANALYSIS.md` §8.2 for Rust, Kotlin, and Swift. `test_check_size.py` has its unit tests |
| `check_release_features.py` | The release feature check of `docs/STATIC-ANALYSIS.md` §3.5: no `test-` feature in the dependency graph of `pact-ffi`. `test_check_release_features.py` has its unit tests |
| `test_ios_entitlements.py` | The check of `docs/ARCHITECTURE.md` §13.4: the entitlements file of the iOS application sets the default Data Protection class to Complete, and each configuration of the application target uses that file |
| `check_enhanced_security.py` | The Enhanced Security check of `docs/STATIC-ANALYSIS.md` §5.6: the entitlements of the iOS application and its build settings. `apps/ios/check-enhanced-security.sh` runs it. `test_check_enhanced_security.py` has its unit tests |
