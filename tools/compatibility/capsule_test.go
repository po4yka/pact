// SPDX-License-Identifier: MPL-2.0

// This host-only reference uses Go 1.27.4 standard library implementations.
// The deterministic random source is available only in Go tests.
package compatibility

import (
	"bytes"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/hpke"
	"crypto/mldsa"
	"crypto/rand"
	"crypto/sha256"
	"crypto/sha512"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"math/big"
	"os"
	"testing"
	"testing/cryptotest"
)

var emit = flag.Bool("emit-capsule", false, "print the public compatibility input as JSON")
var returned = flag.String("returned-capsule", "", "open a raw capsule from a second provider")

// Only lengths used by this small, fixed reference object are supported.
func bstr(value []byte) []byte {
	var head []byte
	switch n := len(value); {
	case n < 24:
		head = []byte{0x40 + byte(n)}
	case n < 256:
		head = []byte{0x58, byte(n)}
	case n < 65536:
		head = binary.BigEndian.AppendUint16([]byte{0x59}, uint16(n))
	default:
		panic("reference byte string exceeds 65535 bytes")
	}
	return append(head, value...)
}

func join(parts ...[]byte) []byte { return bytes.Join(parts, nil) }

func mustHex(t *testing.T, value string) []byte {
	t.Helper()
	b, err := hex.DecodeString(value)
	if err != nil {
		t.Fatal(err)
	}
	return b
}

func testPayload(t *testing.T) []byte {
	t.Helper()
	// This text is a CBOR data item in a test domain. It cannot authorize an intent.
	object := append([]byte{0x73}, []byte("Pact/SealFixture/1!")...)
	classic, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	digest := sha256.Sum256(object)
	r, s, err := ecdsa.Sign(rand.Reader, classic, digest[:])
	if err != nil {
		t.Fatal(err)
	}
	order := classic.Curve.Params().N
	if s.Cmp(new(big.Int).Rsh(new(big.Int).Set(order), 1)) > 0 {
		s.Sub(order, s)
	}
	if !ecdsa.Verify(&classic.PublicKey, digest[:], r, s) {
		t.Fatal("P-256 signature did not verify")
	}
	raw := append(r.FillBytes(make([]byte, 32)), s.FillBytes(make([]byte, 32))...)
	pq, err := mldsa.GenerateKey(mldsa.MLDSA87())
	if err != nil {
		t.Fatal(err)
	}
	sig, err := pq.Sign(rand.Reader, object, nil)
	if err != nil {
		t.Fatal(err)
	}
	if err := mldsa.Verify(pq.Public().(*mldsa.PublicKey), object, sig, nil); err != nil {
		t.Fatal(err)
	}
	return join([]byte{0xa3, 0}, bstr(object), []byte{1}, bstr(raw), []byte{2}, bstr(sig))
}

func TestCapsule(t *testing.T) {
	cryptotest.SetGlobalRandom(t, 1)
	// Published recipient material from draft-ietf-hpke-pq-05 Appendix A.5.1.
	ikm := mustHex(t, "c8575d137deab99ac98fb0873048c83c3a1f47ef5b409f609c0ca652f58c83e0")
	key, err := hpke.MLKEM768X25519().DeriveKeyPair(ikm)
	if err != nil {
		t.Fatal(err)
	}
	seed, err := key.Bytes()
	if err != nil {
		t.Fatal(err)
	}
	if hex.EncodeToString(seed) != "b6bfa0299b955e85224df2e468f29eeab377ff3b96d4462b39447a22d32b91be" ||
		fmt.Sprintf("%x", sha256.Sum256(key.PublicKey().Bytes())) != "ad42b3d8669605eb351273b945e2f4bfe62986517b411e606c225d96d4de9099" {
		t.Fatal("key derivation differs from the draft-05 recipient key")
	}

	// Fixed public inputs stand for an authenticated local route and bundle hash.
	id := bytes.Repeat([]byte{0x11}, 32)
	route := bytes.Repeat([]byte{0x22}, 32)
	bundleHash := bytes.Repeat([]byte{0x33}, 64)
	aad := join([]byte{0xa4, 0, 1, 1, 1, 2}, bstr(id), []byte{3}, bstr(route))
	infoInput := join([]byte{0x84, 0x6b}, []byte("Pact/HPKE/1"), []byte{1}, bstr(bundleHash), []byte{7})
	info := sha512.Sum512(infoInput)
	plaintext := testPayload(t)
	enc, sender, err := hpke.NewSender(key.PublicKey(), hpke.HKDFSHA256(), hpke.AES256GCM(), info[:])
	if err != nil {
		t.Fatal(err)
	}
	ct, err := sender.Seal(aad, plaintext)
	if err != nil {
		t.Fatal(err)
	}
	open := func(enc, ct, aad, info []byte) ([]byte, error) {
		recipient, err := hpke.NewRecipient(enc, key, hpke.HKDFSHA256(), hpke.AES256GCM(), info)
		if err != nil {
			return nil, err
		}
		return recipient.Open(aad, ct)
	}
	out, err := open(enc, ct, aad, info[:])
	if err != nil || !bytes.Equal(out, plaintext) {
		t.Fatalf("open: %v, plaintext match: %v", err, bytes.Equal(out, plaintext))
	}
	flip := func(b []byte) []byte {
		result := bytes.Clone(b)
		result[len(result)-1] ^= 1
		return result
	}
	for _, test := range []struct {
		name               string
		enc, ct, aad, info []byte
	}{
		{"changed header", enc, ct, flip(aad), info[:]},
		{"changed bundle context", enc, ct, aad, flip(info[:])},
		{"changed encapsulation", flip(enc), ct, aad, info[:]},
		{"changed tag", enc, flip(ct), aad, info[:]},
	} {
		// All four encapsulations have the correct size and a usable X25519 point.
		// These inputs must reach AEAD authentication, including the changed key.
		recipient, err := hpke.NewRecipient(test.enc, key, hpke.HKDFSHA256(), hpke.AES256GCM(), test.info)
		if err != nil {
			t.Fatalf("%s failed during setup: %v", test.name, err)
		}
		out, err := recipient.Open(test.aad, test.ct)
		if err == nil || out != nil {
			t.Fatalf("%s: expected Open to fail with no plaintext", test.name)
		}
	}
	// A truncated encapsulation is a format error during recipient setup.
	if _, err := hpke.NewRecipient(enc[:len(enc)-1], key, hpke.HKDFSHA256(), hpke.AES256GCM(), info[:]); err == nil {
		t.Fatal("recipient setup accepted a truncated encapsulation")
	}
	if len(enc) != 1120 || len(ct) != len(plaintext)+16 {
		t.Fatal("wrong KEM or AEAD size")
	}
	prefix := join([]byte{0xa3, 0}, aad, []byte{1, 0x59, 0x04, 0x60})
	middle := binary.BigEndian.AppendUint16([]byte{2, 0x59}, uint16(len(ct)))
	capsule := join(prefix, enc, middle, ct)
	const expected = "6bbefb01920e8db92e5c5faec8e735eab61d3a45aa73f8275a18b7e09f98d3da"
	fingerprint := fmt.Sprintf("%x", sha256.Sum256(capsule))
	if fingerprint != expected {
		t.Fatalf("reference capsule SHA-256: got %s, want %s (generator: Go 1.27.4)", fingerprint, expected)
	}
	t.Logf("%d bytes, SHA-256 %s", len(capsule), fingerprint)
	if *emit {
		data, err := json.Marshal(map[string][]byte{"capsule": capsule, "plaintext": plaintext,
			"seed": seed, "pk": key.PublicKey().Bytes(), "infoInput": infoInput, "aad": aad})
		if err != nil {
			t.Fatal(err)
		}
		fmt.Println(string(data))
	}
	if *returned != "" {
		b, err := os.ReadFile(*returned)
		if err != nil {
			t.Fatal(err)
		}
		afterEnc := len(prefix) + len(enc)
		if len(b) != len(capsule) || !bytes.HasPrefix(b, prefix) || !bytes.HasPrefix(b[afterEnc:], middle) {
			t.Fatal("wrong returned capsule framing")
		}
		out, err := open(b[len(prefix):afterEnc], b[afterEnc+len(middle):], aad, info[:])
		if err != nil || !bytes.Equal(out, plaintext) {
			t.Fatalf("returned capsule: %v, plaintext match: %v", err, bytes.Equal(out, plaintext))
		}
	}
}
