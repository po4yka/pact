#!/bin/sh
# SPDX-License-Identifier: MPL-2.0
#
# Fetches the pinned Wycheproof files, checks their SHA-256, and converts them
# into the line format that the spike reads. Needs curl, jq and shasum.
#
# Line format, fields separated by one space, "-" for empty bytes. A line
# "key <public key>" starts a test group; each test line after it uses that key:
#   mldsa87.txt: <tcId> <valid|invalid> <context> <message> <signature>
#   p256.txt:    <tcId> <valid|invalid> <message> <r || s>
# The P-256 key is the uncompressed point. A test without a "ctx" field has the
# empty context.
set -eu

commit=c0cfeee0654850a5f407628a00381e6e685227cd
base="https://raw.githubusercontent.com/C2SP/wycheproof/$commit/testvectors_v1"
out=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -sfSL -o "$work/mldsa.json" "$base/mldsa_87_verify_test.json"
curl -sfSL -o "$work/p256.json" "$base/ecdsa_secp256r1_sha256_p1363_test.json"
(cd "$work" && shasum -a 256 -c - <<SUMS
54adffe10f6dad7941ffd97f77ad4e5c85cb3a54d44cf5ce1c95cb1757b9ba14  mldsa.json
c60de693930e386c3a5472d08081623ef8504decc54b38ac01ec6b2a2575c986  p256.json
SUMS
)

jq -r 'def h: if . == "" then "-" else . end;
  .testGroups[] | "key \(.publicKey|h)",
  (.tests[] | "\(.tcId) \(.result) \((.ctx // "")|h) \(.msg|h) \(.sig|h)")' \
  "$work/mldsa.json" > "$out/mldsa87.txt"
jq -r 'def h: if . == "" then "-" else . end;
  .testGroups[] | "key \(.publicKey.uncompressed|h)",
  (.tests[] | "\(.tcId) \(.result) \(.msg|h) \(.sig|h)")' \
  "$work/p256.json" > "$out/p256.txt"
