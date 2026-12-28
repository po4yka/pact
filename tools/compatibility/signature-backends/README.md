<!-- SPDX-License-Identifier: MPL-2.0 -->

# Signature backend spike

This standalone Cargo project compares RustCrypto, libcrux, and aws-lc-rs for the two signatures of `Pact-Sign-1`: ECDSA P-256 with SHA-256 and pure ML-DSA-87. It is the comparison spike of [CRYPTOGRAPHY.md §14.1](../../../docs/CRYPTOGRAPHY.md#141-selection-criteria). No release crate depends on it. The results and the recommendation are in [the research note](../../../docs/research/2026-12-04-signature-backend-spike.md). The note records the versions of 4 December 2026. `Cargo.toml` can have newer pins.

The program runs the Wycheproof vectors, the public key encoding checks, the interop matrix, and a short timing for each backend. It prints a report and exits with code 1 if a backend gives a wrong result. Each adapter in `src/backend.rs` calls the public API of its crate and adds no check beyond what the API types require.

## Vectors

`vectors/convert.sh` downloads two Wycheproof files at a pinned commit, checks their SHA-256, and writes `mldsa87.txt` and `p256.txt`. It needs curl, jq, and shasum. The vectors are Apache-2.0 data of the Wycheproof project. Run the script again only to change the pin.

The line format separates the fields with one space and writes `-` for empty bytes. A line `key <public key>` starts a test group, and each test line after it uses that key:

- `mldsa87.txt`: `<tcId> <valid|invalid> <context> <message> <signature>`
- `p256.txt`: `<tcId> <valid|invalid> <message> <r || s>`

The P-256 key is the uncompressed point. A test without a context in Wycheproof has the empty context.

## Verify the signatures of a phone

With the path of a log as its argument, the program verifies only the ML-DSA-87 signatures that a phone printed to that log. The [signing and boot check](../../../docs/DEVICE-TEST-PLAN.md#signing-and-boot-check-b5) prints them in the line format of `mldsa87.txt`, with `PACT-CHECK vector` before each line. The exit code is 1 if a backend rejects a signature or if the log has no signature.

## Run

Run each command in this directory. The aws-lc-rs build needs a C compiler. Each command uses its own target directory.

On the host:

```sh
CARGO_TARGET_DIR=$PWD/target cargo run --release
```

On a booted iOS simulator:

```sh
CARGO_TARGET_DIR=$PWD/target cargo build --release --target aarch64-apple-ios-sim
xcrun simctl spawn booted "$PWD/target/aarch64-apple-ios-sim/release/pact-signature-spike"
```

The iPhone device build needs the deployment target of `tools/packaging/build-xcframework.sh`:

```sh
IPHONEOS_DEPLOYMENT_TARGET=27.0 CARGO_TARGET_DIR=$PWD/target cargo build --release --target aarch64-apple-ios
```

On an arm64 Android emulator or device, with NDK `30.0.16248370` and cargo-ndk 4.1.2:

```sh
CARGO_TARGET_DIR=$PWD/target cargo ndk -t arm64-v8a -P 31 build --release
adb push target/aarch64-linux-android/release/pact-signature-spike /data/local/tmp/
adb shell /data/local/tmp/pact-signature-spike
```
