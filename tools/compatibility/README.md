<!-- SPDX-License-Identifier: MPL-2.0 -->

# Compatibility

For a device experiment, use the [Stage B exchange](approval-exchange/README.md) and the [hardware cases](../../docs/DEVICE-TEST-PLAN.md#stage-b). The main apps use a separate [trial journal](../../docs/adr/0039-persistent-requests.md). A host check below does not establish that either app can authorize a key on a physical device.

The [Pact-Seal-2 capsule check](../../docs/CAPSULE-FORMAT.md#reproduce-the-reference-capsule) checks the candidate format with the Go standard library and Apple CryptoKit. Run the host check with Go 1.27.4 from the repository root:

```sh
go test -count=1 -v tools/compatibility/*_test.go
```

The format document gives the reference inputs and the commands for the two-provider exchange.

[TestSecondDevice](introduction_test.go) exercises the [proposed private introduction](../../docs/RECIPIENT-KEY-LIFECYCLE.md#second-device-introduction) with three independent key sets. It starts with two established links and a signed admission. It carries the offer through the existing device, then uses the new routes for direct key confirmation and traffic. The fixture uses test-only bundles, message types and in-memory state. Native providers, vault transactions and the final pairing transcript require separate tests.

The [storage probe](storage_probe.py) exercises the [vault and archive format](../../docs/VAULT-AND-ARCHIVE.md) on the host. It needs Python 3.11+, cryptography 46.0.7, libsodium 1.0.22 and SQLite with strict tables and WAL support. With these tools available, run:

```sh
python3 tools/compatibility/storage_probe.py -v
```

If the loader cannot locate libsodium, set `PACT_PROBE_SODIUM` to its full library path. All probe inputs are public test data.

The [signature backend spike](signature-backends/README.md) compares RustCrypto, libcrux, and aws-lc-rs for ECDSA P-256 and ML-DSA-87 with the Wycheproof vectors, on the host, the iOS simulator, and an Android emulator. It is a standalone Cargo project outside the release workspace.
