# SPDX-License-Identifier: MPL-2.0
"""Host compatibility checks for the candidate vault and archive envelopes.

Uses only public test inputs. Run with Python 3.11+, cryptography 46.0.7 and
libsodium 1.0.22. Set PACT_PROBE_SODIUM to the full library path if necessary.
These host libraries do not enter the application or its dependency graph.
"""

import ctypes
import ctypes.util
import hashlib
import io
import os
import sqlite3
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.kdf.argon2 import Argon2id
from cryptography.hazmat.primitives.kdf.hkdf import HKDF


def head(major, value):
    """Encode a CBOR argument of the appropriate width."""
    if value < 24:
        return bytes([major * 32 + value])
    for i, width in enumerate((1, 2, 4, 8)):
        if value < 1 << (8 * width):
            return bytes([major * 32 + 24 + i]) + value.to_bytes(width, "big")
    raise ValueError("argument too large")


def cbor(value):
    """Encode the five CBOR types used by the public probe inputs."""
    if isinstance(value, int):
        return head(0, value)
    if isinstance(value, bytes):
        return head(2, len(value)) + value
    if isinstance(value, str):
        raw = value.encode("utf-8")
        return head(3, len(raw)) + raw
    if isinstance(value, list):
        return head(4, len(value)) + b"".join(map(cbor, value))
    if isinstance(value, dict):
        fields = sorted((cbor(k), cbor(v)) for k, v in value.items())
        return head(5, len(fields)) + b"".join(k + v for k, v in fields)
    raise TypeError(type(value))


class XChaCha:
    """libsodium combined-mode calls for short, public test messages only."""

    def __init__(self):
        name = os.getenv("PACT_PROBE_SODIUM") or ctypes.util.find_library("sodium")
        if not name:
            raise RuntimeError("Set PACT_PROBE_SODIUM to the installed libsodium library")
        lib = ctypes.CDLL(name)
        if lib.sodium_init() < 0:
            raise RuntimeError("libsodium initialization failed")
        buf, size, out_len = ctypes.c_void_p, ctypes.c_ulonglong, ctypes.POINTER(ctypes.c_ulonglong)
        self.encrypt = lib.crypto_aead_xchacha20poly1305_ietf_encrypt
        self.encrypt.argtypes = [buf, out_len, buf, size, buf, size, buf, buf, buf]
        self.decrypt = lib.crypto_aead_xchacha20poly1305_ietf_decrypt
        self.decrypt.argtypes = [buf, out_len, buf, buf, size, buf, size, buf, buf]

    def seal(self, key, nonce, message, aad):
        if (len(key), len(nonce)) != (32, 24):
            raise ValueError("invalid key or nonce")
        out = ctypes.create_string_buffer(len(message) + 16)
        written = ctypes.c_ulonglong()
        if self.encrypt(out, ctypes.byref(written), message, len(message), aad, len(aad), None, nonce, key):
            raise ValueError("encryption failed")
        return out.raw[:written.value]

    def open(self, key, nonce, sealed, aad):
        if (len(key), len(nonce)) != (32, 24) or len(sealed) < 16:
            raise ValueError("invalid key, nonce or ciphertext")
        out = ctypes.create_string_buffer(len(sealed))
        written = ctypes.c_ulonglong()
        if self.decrypt(out, ctypes.byref(written), None, sealed, len(sealed), aad, len(aad), nonce, key):
            raise ValueError("authentication failed")
        return out.raw[:written.value]


def read_cbor(data):
    """Decode only the bounded types used by the host examples."""
    if len(data) > 16 * 1024 * 1024:
        raise ValueError("object too large")
    source = io.BytesIO(data)

    def take(size):
        raw = source.read(size)
        if len(raw) != size:
            raise ValueError("truncated field")
        return raw

    def item(depth):
        if depth > 16:
            raise ValueError("nesting limit")
        major, size = divmod(take(1)[0], 32)
        if size >= 28:
            raise ValueError("unsupported length")
        if size >= 24:
            size = int.from_bytes(take(1 << (size - 24)), "big")
        if major == 0:
            return size
        if major in (2, 3) and size <= len(data):
            raw = take(size)
            return raw if major == 2 else raw.decode("utf-8")
        if major == 4 and size <= 4096:
            return [item(depth + 1) for _ in range(size)]
        if major == 5 and size <= 64:
            result = {}
            for _ in range(size):
                key = item(depth + 1)
                if type(key) is not int or key in result:
                    raise ValueError("invalid map key")
                result[key] = item(depth + 1)
            return result
        raise ValueError("unsupported field")

    result = item(0)
    if source.read(1) or cbor(result) != data:
        raise ValueError("noncanonical or trailing bytes")
    return result


def destination_record(ident, nonce):
    """The probe destination has a public test DEK and a fixed generation."""
    vault_id, salt, dek = (bytes([i]) * 32 for i in (8, 9, 10))
    info = cbor(["Pact/VaultRecord/1", vault_id, 2, ident])
    key = HKDF(hashes.SHA512(), 32, salt, info).derive(dek)
    header = {0: 1, 1: vault_id, 2: ident, 3: 2, 4: 1, 5: 1, 6: nonce}
    return key, cbor(header)


def probe_import(db, aead, file, credential, derive_password):
    """Import the public contact-description example into the probe database."""
    envelope = read_cbor(file)
    if type(envelope) is not dict or set(envelope) != {0, 1}:
        raise ValueError("invalid archive")
    header, sealed = envelope[0], envelope[1]
    if (type(header) is not dict or set(header) != set(range(5)) or header[0] != 1
            or header[2] != 1 or type(header[3]) is not bytes or len(header[3]) != 24
            or type(sealed) is not bytes or len(sealed) < 16):
        raise ValueError("invalid header")
    mode, params = header[1], header[4]
    if mode == 1 and params == {}:
        key = credential
    elif mode == 2 and isinstance(params, dict) and isinstance(params.get(1), bytes):
        if (len(params[1]) != 16 or params != {0: 19, 1: params[1], 2: 65536, 3: 3, 4: 4, 5: 32}):
            raise ValueError("unsupported KDF")
        key = derive_password(params[1], credential)
    else:
        raise ValueError("unsupported key mode")
    items = read_cbor(aead.open(key, header[3], sealed, cbor(header)))
    if type(items) is not list:
        raise ValueError("invalid items")
    with db:
        for item in items:
            if (type(item) is not dict or set(item) != {0, 1, 2} or item[0] != 2
                    or type(item[1]) is not bytes or len(item[1]) != 32
                    or type(item[2]) is not dict or set(item[2]) != {0}
                    or type(item[2][0]) is not str or len(cbor(item)) > 256 * 1024):
                raise ValueError("invalid contact fields")
            nonce = os.urandom(24)
            record_key, aad = destination_record(item[1], nonce)
            sealed_row = aead.seal(record_key, nonce, cbor(item[2]), aad)
            db.execute("INSERT INTO records VALUES (?, ?, ?)", (item[1], nonce, sealed_row))


class StorageProbe(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.aead = XChaCha()

    def test_vault_slot_version_and_snapshot(self):
        vault, ident, salt, dek = (bytes([i]) * 32 for i in range(1, 5))
        info = cbor(["Pact/VaultRecord/1", vault, 7, ident])
        key = HKDF(hashes.SHA512(), 32, salt, info).derive(dek)
        header = {0: 1, 1: vault, 2: ident, 3: 7, 4: 1, 5: 1, 6: bytes(24)}
        record = self.aead.seal(key, header[6], cbor(42), cbor(header))
        self.assertEqual(self.aead.open(key, header[6], record, cbor(header)), cbor(42))
        for field, value in ((1, ident), (2, vault), (3, 6), (4, 2), (5, 2)):
            with self.subTest(field=field), self.assertRaises(ValueError):
                self.aead.open(key, header[6], record, cbor(header | {field: value}))

        current = header | {4: 2, 6: bytes([1]) * 24}
        updated = self.aead.seal(key, current[6], cbor(43), cbor(current))
        digest = hashlib.sha512(updated).digest()
        self.assertNotEqual(hashlib.sha512(record).digest(), digest)
        # A matching old header and ciphertext still authenticate together.
        self.assertEqual(self.aead.open(key, header[6], record, cbor(header)), cbor(42))

    def test_archive_authentication(self):
        nonce = bytes(range(24))
        salt = bytes(range(16))
        password_key = Argon2id(salt=salt, length=32, iterations=3, lanes=4,
                               memory_cost=65536).derive(b"host probe password")
        params = {0: 19, 1: salt, 2: 65536, 3: 3, 4: 4, 5: 32}
        items = cbor([])  # An empty export is valid and contains no private data.
        for mode, key, kdf in ((1, bytes(range(32)), {}), (2, password_key, params)):
            with self.subTest(mode=mode):
                header = {0: 1, 1: mode, 2: 1, 3: nonce, 4: kdf}
                aad = cbor(header)
                sealed = self.aead.seal(key, nonce, items, aad)
                self.assertEqual(self.aead.open(key, nonce, sealed, aad), items)
                for bad_key, bad_seal, bad_aad in (
                    (bytes(32), sealed, aad),
                    (key, sealed[:-1], aad),
                    (key, sealed + b"\0", aad),
                    (key, sealed, cbor(header | {2: 2})),
                ):
                    with self.assertRaises(ValueError):
                        self.aead.open(bad_key, nonce, bad_seal, bad_aad)

    def test_import_transaction(self):
        key = bytes(range(32))
        no_kdf = Mock(side_effect=AssertionError("unexpected password derivation"))

        def contact(number):
            return {0: 2, 1: bytes([number]) * 32, 2: {0: f"Contact {number}"}}

        def archive(items, **options):
            header = {0: 1, 1: options.get("mode", 1), 2: 1, 3: os.urandom(24), 4: options.get("kdf", {})}
            sealed = self.aead.seal(key, header[3], cbor(items), cbor(header))
            return cbor({0: header, 1: sealed})

        good = archive([contact(1), contact(2)])
        forbidden = contact(4)
        forbidden[2][1] = bytes([7]) * 32  # Example of an excluded routing reference.
        bad_last = archive([contact(3), forbidden])
        bad_cost = archive([], mode=2, kdf={0: 19, 1: bytes(16), 2: 65537, 3: 3, 4: 4, 5: 32})
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "probe.db"
            db = sqlite3.connect(path)
            try:
                self.assertEqual(db.execute("PRAGMA journal_mode=WAL").fetchone(), ("wal",))
                db.execute("PRAGMA synchronous=FULL")
                db.execute("CREATE TABLE records (id BLOB PRIMARY KEY, nonce BLOB, sealed BLOB)")
                probe_import(db, self.aead, good, key, no_kdf)
                query = "SELECT id, nonce, sealed FROM records ORDER BY id"
                expected = db.execute(query).fetchall()
                restored = []
                for ident, nonce, sealed in expected:
                    record_key, aad = destination_record(ident, nonce)
                    value = read_cbor(self.aead.open(record_key, nonce, sealed, aad))
                    restored.append({0: 2, 1: ident, 2: value})
                self.assertEqual(restored, [contact(1), contact(2)])
                for file, secret, error in [(good, bytes(32), "authentication failed"),
                                            (good[:-1], key, "truncated field"),
                                            (good + b"A", key, "trailing bytes"),
                                            (bad_cost, key, "unsupported KDF"),
                                            (bad_last, key, "invalid contact fields")]:
                    with self.subTest(error=error), self.assertRaisesRegex(ValueError, error):
                        probe_import(db, self.aead, file, secret, no_kdf)
                    self.assertEqual(db.execute(query).fetchall(), expected)
                no_kdf.assert_not_called()
                db.execute("DELETE FROM records")
            finally:
                db.close()  # Closing the connection also discards the uncommitted deletion.
            reopened = sqlite3.connect(path)
            try:
                self.assertEqual(reopened.execute(query).fetchall(), expected)
            finally:
                reopened.close()


if __name__ == "__main__":
    unittest.main()
