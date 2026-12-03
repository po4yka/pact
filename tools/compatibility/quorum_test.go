// SPDX-License-Identifier: MPL-2.0

package compatibility

import (
	"bytes"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/mldsa"
	"crypto/rand"
	"crypto/sha256"
	"crypto/sha512"
	"math/big"
	"testing"
)

// This reference uses a one-byte message and one-byte evidence in a private test
// domain. No test key, message registry or previous policy is a product input.
type signer struct {
	device  byte
	classic *ecdsa.PrivateKey
	pq      *mldsa.PrivateKey
}

type permittedKey struct {
	device  byte
	classic *ecdsa.PublicKey
	pq      *mldsa.PublicKey
}

type priorPolicy struct {
	identityScope   bool
	subject         byte
	threshold       int
	core            []byte // expected canonical transition from the pinned preceding state
	eligibleDevices int
	keys            map[[64]byte]permittedKey
}

func newSigner(t *testing.T, device byte) signer {
	t.Helper()
	classic, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	pq, err := mldsa.GenerateKey(mldsa.MLDSA87())
	if err != nil {
		t.Fatal(err)
	}
	return signer{device, classic, pq}
}

func (s signer) bundle(t *testing.T) [64]byte {
	t.Helper()
	ec, err := s.classic.PublicKey.Bytes()
	if err != nil {
		t.Fatal(err)
	}
	pq := s.pq.Public().(*mldsa.PublicKey).Bytes()
	return sha512.Sum512(join([]byte{0x82}, bstr(ec), bstr(pq)))
}

func policy(t *testing.T, keys ...signer) priorPolicy {
	// Test event core: identity, preceding state hash, next version and action.
	core := join([]byte{0x84, 1}, bstr(bytes.Repeat([]byte{0x71}, 64)), []byte{4, 2})
	p := priorPolicy{identityScope: true, subject: 1, threshold: 2, core: core, keys: make(map[[64]byte]permittedKey)}
	devices := map[byte]bool{}
	for _, k := range keys {
		devices[k.device] = true
		p.keys[k.bundle(t)] = permittedKey{k.device, &k.classic.PublicKey, k.pq.Public().(*mldsa.PublicKey)}
	}
	p.eligibleDevices = len(devices)
	return p
}

func binding(evidence []byte) []byte {
	if evidence == nil {
		return []byte{0xf6}
	}
	hash := sha512.Sum512(evidence)
	return bstr(hash[:])
}

func eventBody(core, evidence []byte) []byte {
	return join([]byte{0x82}, core, binding(evidence))
}

func eventHash(body []byte) [64]byte {
	const label = "Pact/TrustEvent/1"
	return sha512.Sum512(join([]byte{0x82, 0x60 + byte(len(label))}, []byte(label), body))
}

func endorsementPayload(body []byte) []byte {
	hash := eventHash(body)
	return join([]byte{0x82, 1}, bstr(hash[:]))
}

func ordinaryPayload(evidence []byte) []byte {
	return join([]byte{0x83, 0, 7}, binding(evidence))
}

const fixtureDomain = "Pact/SealFixture/2"

func signingPrefix(device byte, hash [64]byte) []byte {
	return join([]byte{0x84, 0x60 + byte(len(fixtureDomain))}, []byte(fixtureDomain),
		[]byte{device}, bstr(hash[:]))
}

func (s signer) sign(t *testing.T, payload []byte) []byte {
	t.Helper()
	object := join(signingPrefix(s.device, s.bundle(t)), payload)
	digest := sha256.Sum256(object)
	r, lowS, err := ecdsa.Sign(rand.Reader, s.classic, digest[:])
	if err != nil {
		t.Fatal(err)
	}
	n := s.classic.Params().N
	if lowS.Cmp(new(big.Int).Rsh(new(big.Int).Set(n), 1)) > 0 {
		lowS.Sub(n, lowS)
	}
	raw := join(r.FillBytes(make([]byte, 32)), lowS.FillBytes(make([]byte, 32)))
	sig, err := s.pq.Sign(rand.Reader, object, nil)
	if err != nil {
		t.Fatal(err)
	}
	return join([]byte{0xa3, 0}, bstr(object), []byte{1}, bstr(raw), []byte{2}, bstr(sig))
}

func attach(fields []byte, key byte, evidence []byte) []byte {
	if evidence == nil {
		return fields
	}
	fields[0]++
	return join(fields, []byte{key}, bstr(evidence))
}

func envelope(body, evidence []byte, votes ...[]byte) []byte {
	n := len(votes)
	header := []byte{0x80 + byte(n)}
	if n >= 24 {
		header = []byte{0x98, byte(n)}
	}
	return attach(join([]byte{0xa2, 0}, bstr(body), []byte{1}, header, bytes.Join(votes, nil)), 2, evidence)
}

// The reader accepts only the forms used by these fixtures and checks bounds
// before slicing. A product decoder must support the full registered schemas.
type cursor []byte

func (c *cursor) take(n int) ([]byte, bool) {
	if n > len(*c) {
		return nil, false
	}
	b := (*c)[:n]
	*c = (*c)[n:]
	return b, true
}
func (c *cursor) prefix(expected ...byte) bool {
	b, ok := c.take(len(expected))
	return ok && bytes.Equal(b, expected)
}
func (c *cursor) voteCount() (int, bool) {
	h, ok := c.take(1)
	if !ok {
		return 0, false
	}
	if h[0] == 0x98 {
		n, ok := c.take(1)
		if ok && n[0] >= 24 && n[0] <= 55 {
			return int(n[0]), true
		}
	} else if h[0] >= 0x81 && h[0] <= 0x97 {
		return int(h[0] - 0x80), true
	}
	return 0, false
}

func (c *cursor) bstr() ([]byte, bool) {
	h, ok := c.take(1)
	if !ok {
		return nil, false
	}
	switch {
	case h[0] >= 0x40 && h[0] < 0x58:
		return c.take(int(h[0] - 0x40))
	case h[0] == 0x58:
		n, ok := c.take(1)
		if !ok || n[0] < 24 {
			return nil, false
		}
		return c.take(int(n[0]))
	case h[0] == 0x59:
		n, ok := c.take(2)
		if !ok || n[0] == 0 {
			return nil, false
		}
		return c.take(int(n[0])<<8 | int(n[1]))
	}
	return nil, false
}

type proof struct{ object, classic, pq []byte }

func readProofFields(c *cursor) (proof, bool) {
	var p proof
	if !c.prefix(0) {
		return p, false
	}
	obj, ok := c.bstr()
	if !ok || !c.prefix(1) {
		return p, false
	}
	ec, ok := c.bstr()
	if !ok || len(ec) != 64 || !c.prefix(2) {
		return p, false
	}
	pq, ok := c.bstr()
	return proof{obj, ec, pq}, ok && len(pq) == 4627
}

func (p proof) verify(policy priorPolicy, payload []byte) (byte, bool) {
	o := cursor(p.object)
	if !o.prefix(0x84, 0x60+byte(len(fixtureDomain))) || !o.prefix([]byte(fixtureDomain)...) {
		return 0, false
	}
	device, ok := o.take(1)
	if !ok {
		return 0, false
	}
	hash, ok := o.bstr()
	if !ok || len(hash) != 64 || !bytes.Equal(o, payload) {
		return 0, false
	}
	key, ok := policy.keys[[64]byte(hash)]
	if !ok || key.device != device[0] {
		return 0, false
	}
	digest := sha256.Sum256(p.object)
	s := new(big.Int).SetBytes(p.classic[32:])
	if s.Cmp(new(big.Int).Rsh(new(big.Int).Set(key.classic.Params().N), 1)) > 0 {
		return 0, false
	}
	return key.device, ecdsa.Verify(key.classic, digest[:], new(big.Int).SetBytes(p.classic[:32]), s) &&
		mldsa.Verify(key.pq, p.object, p.pq, nil) == nil
}

func readEvidence(c *cursor, present bool, key byte) ([]byte, bool) {
	if !present {
		return nil, len(*c) == 0
	}
	if !c.prefix(key) {
		return nil, false
	}
	b, ok := c.bstr()
	// The test evidence schema is one canonical unsigned integer below 24.
	return b, ok && len(*c) == 0 && len(b) == 1 && b[0] < 24
}

// No carrier, route identity or forwarder is an input to quorum verification.
func (policy priorPolicy) accept(content []byte) bool {
	if len(content) > 256*1024 {
		return false
	}
	c := cursor(content)
	if !c.prefix(0x82) {
		return false
	}
	tag, ok := c.take(1)
	if !ok {
		return false
	}
	switch tag[0] {
	case 0:
		m, ok := c.take(1)
		if !ok {
			return false
		}
		if m[0] != 0xa3 && m[0] != 0xa4 {
			return false
		}
		p, ok := readProofFields(&c)
		if !ok {
			return false
		}
		ev, ok := readEvidence(&c, m[0] == 0xa4, 3)
		if !ok {
			return false
		}
		_, ok = p.verify(policy, ordinaryPayload(ev))
		return ok
	case 1:
		return policy.acceptEvent(c)
	}
	return false
}

func (policy priorPolicy) acceptEvent(raw []byte) bool {
	if len(raw) > 256*1024 {
		return false
	}
	c := cursor(raw)
	m, ok := c.take(1)
	if !ok || (m[0] != 0xa2 && m[0] != 0xa3) || !c.prefix(0) {
		return false
	}
	body, ok := c.bstr()
	if !ok || !c.prefix(1) {
		return false
	}
	n, ok := c.voteCount()
	if !ok || policy.threshold < 1 || n < policy.threshold || n > policy.eligibleDevices {
		return false
	}
	proofs := make([]proof, n)
	for i := range proofs {
		if !c.prefix(0xa3) {
			return false
		}
		proofs[i], ok = readProofFields(&c)
		if !ok {
			return false
		}
	}
	ev, ok := readEvidence(&c, m[0] == 0xa3, 2)
	if !ok || !bytes.Equal(body, eventBody(policy.core, ev)) {
		return false
	}
	seen := map[byte]bool{}
	payload := endorsementPayload(body)
	for _, p := range proofs {
		id, ok := p.verify(policy, payload)
		if !ok || seen[id] {
			return false
		}
		seen[id] = true
	}
	return len(seen) >= policy.threshold
}

// The policy subject is authenticated by the signed event core. Membership is
// the forwarder's local state. No recipient has to identify the last hop.
type circle map[byte]bool

func (p priorPolicy) forForwarding(content []byte, circles []circle, self, contact byte) ([]byte, bool) {
	if !p.identityScope || !bytes.HasPrefix(content, []byte{0x82, 1}) || !p.accept(content) {
		return nil, false
	}
	for _, members := range circles {
		if members[p.subject] && members[self] && members[contact] {
			return bytes.Clone(content), true
		}
	}
	return nil, false
}

func TestVoteCount(t *testing.T) {
	for _, tc := range []struct {
		raw  []byte
		want int
	}{
		{nil, 0}, {[]byte{0x80}, 0}, {[]byte{0x81}, 1}, {[]byte{0x97}, 23},
		{[]byte{0x98}, 0}, {[]byte{0x98, 23}, 0}, {[]byte{0x98, 24}, 24},
		{[]byte{0x98, 55}, 55}, {[]byte{0x98, 56}, 0}, {[]byte{0x9f}, 0},
	} {
		c := cursor(tc.raw)
		got, ok := c.voteCount()
		if got != tc.want || ok != (tc.want > 0) {
			t.Errorf("vote count %x: got %d, %t", tc.raw, got, ok)
		}
	}
}

func TestContent(t *testing.T) {
	alice, bob := newSigner(t, 1), newSigner(t, 2)
	secondAliceKey, outsider := newSigner(t, 1), newSigner(t, 3)
	p := policy(t, alice, bob, secondAliceKey)
	for _, ev := range [][]byte{nil, {3}} {
		body := eventBody(p.core, ev)
		payload := endorsementPayload(body)
		a, b := alice.sign(t, payload), bob.sign(t, payload)
		event := func(raw []byte) []byte { return join([]byte{0x82, 1}, raw) }
		ordinary := func(v, ev []byte) []byte { return join([]byte{0x82, 0}, attach(bytes.Clone(v), 3, ev)) }
		single := alice.sign(t, ordinaryPayload(ev))
		valid := event(envelope(body, ev, a, b))
		if !p.acceptEvent(valid[2:]) || !p.accept(valid) || !p.accept(event(envelope(body, ev, b, a))) || !p.accept(ordinary(single, ev)) {
			t.Fatal("valid content rejected")
		}
		otherEvidence := []byte{4}
		if ev != nil {
			otherEvidence = nil
		}
		badClassic := bytes.Clone(b)
		fields := cursor(badClassic)
		if !fields.prefix(0xa3) {
			t.Fatal("invalid reference endorsement")
		}
		parsed, ok := readProofFields(&fields)
		if !ok {
			t.Fatal("invalid reference signatures")
		}
		clear(parsed.classic)
		badPQ := bytes.Clone(a)
		badPQ[len(badPQ)-1] ^= 1
		differentBody := eventBody(append(bytes.Clone(p.core), 0), ev)
		cases := map[string][]byte{
			"one vote":                          event(envelope(body, ev, a)),
			"one device twice":                  event(envelope(body, ev, a, a)),
			"two keys of one device":            event(envelope(body, ev, a, secondAliceKey.sign(t, payload))),
			"unpermitted device":                event(envelope(body, ev, a, outsider.sign(t, payload))),
			"mixed body hashes":                 event(envelope(body, ev, a, bob.sign(t, endorsementPayload(differentBody)))),
			"invalid classic component":         event(envelope(body, ev, a, badClassic)),
			"invalid PQ component":              event(envelope(body, ev, badPQ, b)),
			"added or removed event evidence":   event(envelope(body, otherEvidence, a, b)),
			"changed event evidence":            event(envelope(body, []byte{5}, a, b)),
			"added or removed message evidence": ordinary(single, otherEvidence),
			"changed message evidence":          ordinary(single, []byte{5}),
			"endorsement as ordinary message":   ordinary(a, ev),
			"ordinary message as vote":          event(envelope(body, ev, single, b)),
			"unknown tag":                       join([]byte{0x82, 2}, valid[2:]),
			"untagged envelope":                 valid[2:],
			"trailing bytes":                    append(bytes.Clone(valid), 0),
		}
		cases["nonminimal tag"] = join([]byte{0x82, 0x18, 1}, valid[2:])
		cases["duplicate body field"] = join([]byte{0x82, 1, valid[2] + 1, 0}, bstr(body), valid[3:])
		relationship := p
		relationship.identityScope = false
		// The relationship core also identifies the addressed contact.
		relationship.core = join([]byte{0x85}, p.core[1:], []byte{9})
		addressedBody := eventBody(relationship.core, ev)
		addressedHash := endorsementPayload(addressedBody)
		addressed := event(envelope(addressedBody, ev, alice.sign(t, addressedHash), bob.sign(t, addressedHash)))
		if !relationship.accept(addressed) {
			t.Fatal("rejected addressed event under its own policy")
		}
		if _, ok := relationship.forForwarding(addressed, []circle{{1: true, 8: true, 9: true}}, 8, 9); ok {
			t.Fatal("forwarded relationship-scoped event")
		}
		for name, data := range cases {
			if p.accept(data) {
				t.Errorf("accepted %s", name)
			}
		}
		for _, circles := range [][]circle{nil, {{1: true, 2: true}, {2: true, 3: true}, {1: true, 3: true}}} {
			if _, ok := p.forForwarding(valid, circles, 2, 3); ok {
				t.Fatal("shared circle required before forwarding")
			}
		}
		if _, ok := p.forForwarding(ordinary(single, ev), []circle{{1: true, 2: true, 3: true}}, 2, 3); ok {
			t.Fatal("ordinary content accepted for identity-wide forwarding")
		}
		stale := p
		stale.core = bytes.Clone(p.core)
		stale.core[len(stale.core)-2]++
		if stale.accept(valid) {
			t.Fatal("accepted event under a different preceding state")
		}
		stricter := p
		stricter.threshold = 3
		if stricter.accept(valid) {
			t.Fatal("accepted fewer votes than the preceding threshold")
		}
	}
}
