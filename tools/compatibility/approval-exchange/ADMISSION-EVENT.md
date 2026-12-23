<!-- SPDX-License-Identifier: MPL-2.0 -->

# Stage B device admission event

D1 is the sole managing device before this transition. Its user admits D2 for test contact checks. Every participant reconstructs the preceding authority from the D1 card pinned in its private setup. D2 gets no management permission. Carol decides separately whether D1 may send her contact data to D2.

## Possession

Let H be SHA-512 and C the canonical CBOR encoding. Let T be the complete 64-byte second fingerprint of the private D1–D2 setup. It commits to both ordered participants, their fresh nonces and their encrypted link setup values. D1 checks T against its own completed setup. Each bundle hash below is the full device bundle hash.

The possession statement S is C([T, D1 device ID, D1 bundle hash, D2 device ID, D2 bundle hash, D2 recipient generation]). All six fields are byte strings. A generation has eight big-endian bytes and must be nonzero. D2 signs a type 14 object with the two approval keys, key usage 3, the approval signing bundle hash, and body S. It encodes the result as an ordinary tag 0 signed object P. D2 then signs a type 13 object with both management keys, key usage 1, and body C([S, P]). Both fields of this body are byte strings with the exact encoded bytes. Both common objects address the D1 member, bind T as the version 1 trust head, and use its first 32 bytes as the setup relationship. Both use the ordinary payload tag 0 with null evidence binding. D1 verifies both objects, both key purposes, all four signatures and the exact statement.

## Authority and evidence

The candidate policy hash is H(C([1, D1 device ID, D1 bundle hash])). The first field is the threshold. The preceding identity state is [1, policy hash, 32 zero bytes, [[D1 device ID, D1 bundle hash, 1, 1]]]. Its head is H(C(["Pact/Trial/TrustState/1", preceding state])). The two permission bits select management and test contact checks, in that order.

Evidence E is C([D2 card bytes, D2 recipient generation, T, signed type 13 bytes]). Each field is a byte string. The event core is [2, 0, preceding head, 2, event ID, D2 bundle hash, [0, 1], policy hash]. Event type 2 selects device admission. Scope 0 selects the identity. The next version is 2. D1 samples a fresh 32-byte event ID. The body is [core, H(E)]. D1 endorses H(C(["Pact/Trial/TrustEvent/1", body])) with Pact-Sign-1 type 4, usage 1, both management keys, the version 1 preceding head and zero recipient and relationship references.

The packet uses Pact-Seal-2 content tag 1. The canonical envelope contains the body bytes at key 0, exactly one endorsement at key 1 and the evidence bytes at key 2. The verifier limits the complete content to 32 KiB, the body to 512 bytes, evidence to 24 KiB, a proof to 12 KiB, and the D2 card to 8 KiB. It checks the endorsement against its pinned D1 management keys, reconstructs the full body and checks possession by key purpose. D2 also compares T to its local setup and the admitted card to its own card. The event can precede Carol's consent and the creation of any direct D2–Carol route.

At the second setup comparison each participant pins the recipient generation of its peer. D1 checks the generation in the D2 proof against its pin. Carol extracts that generation from the accepted event. D1 includes Carol’s verified generation with her card in the type 6 disclosure. The consent body binds the generations of D1, D2 and Carol in that order, after their three bundle hashes. The signed offer and reply must use the pinned recipient generation for D2 and Carol respectively. The encrypted replay root stores all three generation pins across a restart.
