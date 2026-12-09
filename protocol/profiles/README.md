<!-- SPDX-License-Identifier: MPL-2.0 -->

# Profiles

This directory will contain the pinned definition of each cryptographic profile: the algorithms, the parameters, the encodings, and the domain separation labels (`docs/CRYPTOGRAPHY.md` §3).

It has no frozen profile yet. The capsule candidate is [Pact-Seal-2](../../docs/CAPSULE-FORMAT.md), wire ID 2. `Pact-Sign-1` and `Pact-Vault-1` have separate purposes. A change of a pinned profile needs a new profile and user approval (`docs/INVARIANTS.md`, invariant 4).
