<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-035: Details of the repository and CI check scripts

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

Four checks have implementation rules that the text of [STATIC-ANALYSIS.md](../STATIC-ANALYSIS.md) does not state: the REUSE job, the vault provider export check, the Enhanced Security check, and the size check. Each rule prevents a false pass or a false failure.

## Decision

- The `repo` job runs REUSE 6.3.0 as the `fsfe/reuse` image by its index digest. The container runs as root on a workspace of another user, so git needs the workspace as a safe directory. This is the same step as in `fsfe/reuse-action`.
- The `rust-test` job checks the exports of the vault providers with `nm`. A provider function can only register callbacks, so the job expects exactly the two `init_callback_vtable` functions of `securestorageprovider` and `vaultfilesprovider`. The checksum functions are separate and the check does not list them.
- `tools/check_enhanced_security.py` forbids the build settings that let a later build step change the signed entitlements. Today the list has `CODE_SIGN_ALLOW_ENTITLEMENTS_MODIFICATION = YES`.
- `tools/check_enhanced_security.py` compares the type of an entitlement value and the value. In Python `True == 1`, so a comparison of the value alone accepts the number 1 in place of the boolean true.
- `tools/check_size.py` skips build directories also when a file in them is tracked or named on the command line. Git normally ignores them. The check compares only the directories before the first `src` directory, so a source package or module with one of these names is still checked.

## Consequences

- A change of the REUSE version changes the image digest by hand, because Dependabot does not update it ([STATIC-ANALYSIS.md §6.2](../STATIC-ANALYSIS.md)).
- A new provider function with a public export changes the expected list of the export check.
- A new build setting that changes entitlements joins the forbidden list of the Enhanced Security check.

## Code

- `.github/workflows/repo.yml`: the REUSE step and its safe directory setting.
- `.github/workflows/rust.yml`: the step "Check the vault provider exports".
- `tools/check_enhanced_security.py`: `FORBIDDEN_SETTINGS` and `entitlement_defects`.
- `tools/check_size.py`: the build directory skip list.
