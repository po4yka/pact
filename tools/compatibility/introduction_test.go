// SPDX-License-Identifier: MPL-2.0

package compatibility

import (
	"bytes"
	"crypto/hpke"
	"crypto/rand"
	"crypto/sha512"
	"testing"
)

// Each peer keeps its own secrets. A pin contains only public material.
type pin struct {
	id, generation     byte
	management, bundle [64]byte
	verification       priorPolicy
	encryption         hpke.PublicKey
}

type peer struct {
	pin
	signing signer
	key     hpke.PrivateKey
}

func newPeer(t *testing.T, id byte) peer {
	t.Helper()
	key, err := hpke.MLKEM768X25519().GenerateKey()
	if err != nil {
		t.Fatal(err)
	}
	s := newSigner(t, id)
	p := pin{id: id, generation: 1, management: s.bundle(t), verification: policy(t, s), encryption: key.PublicKey()}
	// Test bundle only. The same pin binds the signing pair and the X-Wing key.
	p.bundle = sha512.Sum512(join([]byte{0x84, id, p.generation}, bstr(p.management[:]), bstr(p.encryption.Bytes())))
	return peer{p, s, key}
}

func fresh() []byte {
	b := make([]byte, 32)
	rand.Read(b)
	return b
}

func (p pin) seal(t *testing.T, route, content []byte) []byte {
	t.Helper()
	aad := capsuleHeader(fresh(), route)
	info := sha512.Sum512(capsuleInfoInput(p.bundle[:], p.generation))
	enc, sender, err := hpke.NewSender(p.encryption, hpke.HKDFSHA256(), hpke.AES256GCM(), info[:])
	if err != nil {
		t.Fatal(err)
	}
	ct, err := sender.Seal(aad, content)
	if err != nil {
		t.Fatal(err)
	}
	return join([]byte{0xa3, 0}, aad, []byte{1}, bstr(enc), []byte{2}, bstr(ct))
}

// Check the exact local reference and framing before setting up the recipient.
func (p peer) open(route, capsule []byte) []byte {
	c := cursor(capsule)
	if len(route) != 32 || len(c) > 256*1024 || !c.prefix(0xa3, 0, 0xa4, 0, 1, 1, 2, 2) {
		return nil
	}
	id, ok := c.bstr()
	if !ok || len(id) != 32 || !c.prefix(3) || !c.prefix(bstr(route)...) {
		return nil
	}
	aad := capsule[2 : len(capsule)-len(c)]
	if !c.prefix(1) {
		return nil
	}
	enc, ok := c.bstr()
	if !ok || len(enc) != 1120 || !c.prefix(2) {
		return nil
	}
	ct, ok := c.bstr()
	if !ok || len(ct) < 16 || len(c) != 0 {
		return nil
	}
	info := sha512.Sum512(capsuleInfoInput(p.bundle[:], p.generation))
	r, err := hpke.NewRecipient(enc, p.key, hpke.HKDFSHA256(), hpke.AES256GCM(), info[:])
	if err != nil {
		return nil
	}
	content, err := r.Open(aad, ct)
	if err != nil {
		return nil
	}
	return content
}

// Message numbers and bundle layouts belong to the host test domain only.
func (p peer) message(t *testing.T, to pin, kind byte, context, data []byte) []byte {
	body := join([]byte{0x83, 0, 0x84, kind, to.id}, bstr(context), bstr(data), []byte{0xf6})
	return join([]byte{0x82, 0}, p.signing.sign(t, body))
}

func (from pin) read(to pin, kind byte, context, content []byte) []byte {
	c := cursor(content)
	if !c.prefix(0x82, 0, 0xa3) {
		return nil
	}
	proof, ok := readProofFields(&c)
	if !ok || len(c) != 0 {
		return nil
	}
	payload, ok := bytes.CutPrefix(proof.object, signingPrefix(from.id, from.management))
	if !ok {
		return nil
	}
	c = payload
	if !c.prefix(0x83, 0, 0x84, kind, to.id) || !c.prefix(bstr(context)...) {
		return nil
	}
	data, ok := c.bstr()
	if !ok || !c.prefix(0xf6) || len(c) != 0 {
		return nil
	}
	if _, ok := proof.verify(from.verification, payload); !ok {
		return nil
	}
	return data
}

// The test policy permits one existing device to admit the named bundle.
// Only the relationship-specific exchange can issue a routing reference.
func admissionPolicy(broker, device pin) priorPolicy {
	p := broker.verification
	p.threshold = 1
	p.core = join([]byte{0x82}, p.core, bstr(device.bundle[:]))
	return p
}

func admit(t *testing.T, broker peer, device pin) []byte {
	t.Helper()
	p := admissionPolicy(broker.pin, device)
	body := eventBody(p.core, nil)
	return envelope(body, nil, broker.signing.sign(t, endorsementPayload(body)))
}

const (
	keyChallenge byte = iota + 1
	keyAck
	traffic
	contactPin
	routeOffer
	submitOffer
	routeIntroduction
	routeReply
	contactConsent
)

// Roles come from the order D1, D2, Carol. Each bundle commits to its key
// generation. The caller reconstructs this context from local pins.
func linkContext(relationship []byte, admission [64]byte, broker, added, contact pin) []byte {
	policyHash := sha512.Sum512([]byte{0x82, 4, 1}) // test policy version and threshold
	return join([]byte{0x88}, bstr(relationship), bstr(admission[:]),
		bstr(broker.bundle[:]), bstr(added.bundle[:]), bstr(contact.bundle[:]),
		bstr(policyHash[:]), []byte{1, 2}) // signature profile, capsule profile
}

// Only accept a complete array of fixed-width fields in the test schema.
func fields(raw []byte, count byte) [][]byte {
	c := cursor(raw)
	if !c.prefix(0x80 + count) {
		return nil
	}
	var values [][]byte
	for range count {
		v, ok := c.bstr()
		if !ok || len(v) != 32 {
			return nil
		}
		values = append(values, v)
	}
	if len(c) != 0 {
		return nil
	}
	return values
}

// Model one endpoint of §6.2 after both directional references are known.
// The saved capsule stands for the immutable outbox entry in the protocol.
type confirmation struct {
	local            peer
	remote           pin
	in, out          []byte
	transcript       []byte
	secret, savedAck []byte
	answered         [64]byte
	proved, closed   bool
}

func (s *confirmation) active() bool {
	return !s.closed && s.proved && s.savedAck != nil
}

func (s *confirmation) context(kind byte) []byte {
	if kind == keyChallenge {
		return s.transcript
	}
	digest := sha512.Sum512(s.transcript)
	if kind == keyAck {
		// Include the pairing ID, the ordered bundles and the transcript hash.
		return join([]byte{0x82}, s.transcript, bstr(digest[:]))
	}
	return digest[:]
}

func (s *confirmation) send(t *testing.T, kind byte, data []byte) []byte {
	if s.closed || (kind == traffic && !s.active()) {
		return nil
	}
	content := s.local.message(t, s.remote, kind, s.context(kind), data)
	return s.remote.seal(t, s.out, content)
}

func (s *confirmation) receive(kind byte, capsule []byte) []byte {
	if s.closed || (kind == traffic && !s.active()) {
		return nil
	}
	content := s.local.open(s.in, capsule)
	return s.remote.read(s.local.pin, kind, s.context(kind), content)
}

func (s *confirmation) answer(t *testing.T, capsule []byte) []byte {
	if s.closed || len(capsule) > 256*1024 {
		return nil
	}
	digest := sha512.Sum512(capsule)
	if s.savedAck != nil {
		if digest != s.answered {
			return nil
		}
		return s.savedAck
	}
	challenge := s.receive(keyChallenge, capsule)
	if len(challenge) != 32 || bytes.Equal(challenge, s.secret) {
		return nil
	}
	s.answered = digest
	s.savedAck = s.send(t, keyAck, challenge)
	clear(challenge)
	if s.active() {
		clear(s.secret)
	}
	return s.savedAck
}

func (s *confirmation) confirm(capsule []byte) bool {
	if s.proved {
		return false
	}
	ack := s.receive(keyAck, capsule)
	if len(ack) != 32 || !bytes.Equal(ack, s.secret) {
		return false
	}
	s.proved = true
	clear(ack)
	if s.active() {
		clear(s.secret)
	}
	return true
}

func checkDirectExchange(t *testing.T, d2, carol *confirmation) {
	t.Helper()
	early := d2.local.message(t, carol.local.pin, traffic, d2.context(traffic), []byte{7})
	if d2.send(t, traffic, []byte{7}) != nil || carol.receive(traffic, d2.remote.seal(t, d2.out, early)) != nil {
		t.Fatal("pending route accepted ordinary traffic")
	}

	d2Challenge := d2.send(t, keyChallenge, d2.secret)
	carolChallenge := carol.send(t, keyChallenge, carol.secret)
	d2Ack := d2.answer(t, carolChallenge)
	carolAck := carol.answer(t, d2Challenge)
	if d2Ack == nil || carolAck == nil || d2.active() || carol.active() {
		t.Fatal("invalid pending confirmation")
	}
	if d2.confirm(carolChallenge) || d2.confirm(carol.send(t, keyAck, carol.secret)) {
		t.Fatal("accepted a challenge or a reflected secret as an acknowledgment")
	}
	other := *carol
	other.transcript = bytes.Clone(carol.transcript)
	other.transcript[0] ^= 1
	if d2.confirm(other.send(t, keyAck, d2.secret)) {
		t.Fatal("accepted the right secret with the wrong transcript")
	}
	closed := *d2
	closed.closed = true
	if closed.confirm(carolAck) || closed.answer(t, carolChallenge) != nil || closed.active() {
		t.Fatal("reopened a closed introduction")
	}
	if !carol.confirm(d2Ack) || !carol.active() || d2.active() {
		t.Fatal("lost acknowledgment must leave its recipient waiting")
	}
	retry := carol.answer(t, d2Challenge)
	if !bytes.Equal(retry, carolAck) || !d2.confirm(retry) || !d2.active() {
		t.Fatal("retry failed to deliver the original acknowledgment")
	}
	for _, direction := range [][2]*confirmation{{d2, carol}, {carol, d2}} {
		sender, receiver := direction[0], direction[1]
		data := fresh()
		if !bytes.Equal(receiver.receive(traffic, sender.send(t, traffic, data)), data) {
			t.Fatal("direct delivery failed after confirmation")
		}
	}
}

func TestSecondDevice(t *testing.T) {
	d1, d2, carol := newPeer(t, 1), newPeer(t, 2), newPeer(t, 3)
	admission := admit(t, d1, d2.pin)
	previous := admissionPolicy(d1.pin, d2.pin)
	if !previous.acceptEvent(admission) || previous.acceptEvent(admit(t, d2, d2.pin)) {
		t.Fatal("admission must come from the preceding authority")
	}
	stricter := previous
	stricter.threshold = 2
	if stricter.acceptEvent(admission) || admissionPolicy(d1.pin, carol.pin).acceptEvent(admission) {
		t.Fatal("accepted an insufficient quorum or the wrong bundle")
	}
	event := eventHash(eventBody(previous.core, nil))
	setupToD2, setupToD1 := fresh(), fresh()
	routes := map[[32]byte]bool{}
	for _, contact := range []peer{carol, newPeer(t, 4)} {
		in, out := introduceContact(t, d1, d2, contact, event, setupToD2, setupToD1)
		for _, ref := range [][]byte{in, out} {
			if routes[[32]byte(ref)] || bytes.Contains(admission, ref) {
				t.Fatal("reused or published a contact-specific reference")
			}
			routes[[32]byte(ref)] = true
		}
	}
}

func introduceContact(t *testing.T, d1, d2, carol peer, event [64]byte, setupToD2, setupToD1 []byte) ([]byte, []byte) {
	t.Helper()
	// Neither the published bundle nor the accepted event provides a route.
	oldRoute := fresh() // Carol issued this reference to D1 only.
	unrouted := d2.pin.seal(t, oldRoute, []byte{0})
	if d2.open(nil, unrouted) != nil || d2.open(fresh(), unrouted) != nil {
		t.Fatal("admission enabled trial decryption or reuse of D1's route")
	}

	// This relationship requires Carol's consent before disclosing her pin.
	relationship := fresh()
	ctx := linkContext(relationship, event, d1.pin, d2.pin, carol.pin)
	backToD1 := fresh()
	disclose := func(reply []byte) []byte {
		choice := carol.read(d1.pin, contactConsent, ctx, d1.open(backToD1, reply))
		if !bytes.Equal(choice, []byte{1}) {
			return nil
		}
		pins := d1.message(t, d2.pin, contactPin, event[:], ctx)
		return d2.pin.seal(t, setupToD2, pins)
	}
	consent := func(choice byte) []byte {
		return d1.pin.seal(t, backToD1, carol.message(t, d1.pin, contactConsent, ctx, []byte{choice}))
	}
	if disclose(nil) != nil || disclose(consent(0)) != nil {
		t.Fatal("disclosed a pin without the required contact consent")
	}
	gotPins := d1.read(d2.pin, contactPin, event[:], d2.open(setupToD2, disclose(consent(1))))
	if !bytes.Equal(gotPins, ctx) {
		t.Fatal("could not bind the contact to the setup link")
	}

	// Only D2 knows its pending inbound route until it issues the offer.
	toD2 := fresh()
	offerFields := join([]byte{0x83}, bstr(fresh()), bstr(fresh()), bstr(toD2))
	offer := d2.message(t, carol.pin, routeOffer, gotPins, offerFields)
	submit := d2.message(t, d1.pin, submitOffer, ctx, offer)
	received := d2.read(d1.pin, submitOffer, ctx, d1.open(setupToD1, d1.pin.seal(t, setupToD1, submit)))
	if !bytes.Equal(received, offer) || fields(d2.read(carol.pin, routeOffer, ctx, received), 3) == nil {
		t.Fatal("broker received an invalid offer")
	}
	introduce := func(inner []byte) []byte {
		wrapper := d1.message(t, carol.pin, routeIntroduction, ctx, inner)
		return carol.pin.seal(t, oldRoute, wrapper)
	}
	accept := func(expected, capsule []byte) []byte {
		inner := d1.read(carol.pin, routeIntroduction, expected, carol.open(oldRoute, capsule))
		return d2.read(carol.pin, routeOffer, expected, inner)
	}
	introduction := introduce(received)
	substituted := d1.message(t, carol.pin, routeOffer, ctx, offerFields)
	wrongAdmission := event
	wrongAdmission[0] ^= 1
	if accept(ctx, introduce(substituted)) != nil ||
		accept(ctx, introduce(d2.message(t, d1.pin, routeOffer, ctx, offerFields))) != nil ||
		accept(linkContext(fresh(), event, d1.pin, d2.pin, carol.pin), introduction) != nil ||
		accept(linkContext(relationship, wrongAdmission, d1.pin, d2.pin, carol.pin), introduction) != nil ||
		accept(ctx, carol.pin.seal(t, oldRoute, received)) != nil {
		t.Fatal("accepted an unbound or improperly brokered offer")
	}
	accepted := accept(ctx, introduction)
	offered := fields(accepted, 3)
	if offered == nil {
		t.Fatal("Carol could not authenticate the introduction")
	}

	// Carol learns the first route solely from the signed offer. D2 learns
	// the reverse route solely from Carol's direct, encrypted response.
	toCarol := fresh()
	replyFields := join([]byte{0x82}, bstr(fresh()), bstr(toCarol))
	carolOffer := join([]byte{0x82}, ctx, accepted)
	reply := carol.message(t, d2.pin, routeReply, carolOffer, replyFields)
	replyCapsule := d2.pin.seal(t, offered[2], reply)
	d2Offer := join([]byte{0x82}, gotPins, offerFields)
	opened := d2.open(toD2, replyCapsule)
	returned := carol.read(d2.pin, routeReply, d2Offer, opened)
	reverse := fields(returned, 2)
	if reverse == nil || bytes.Equal(toD2, reverse[1]) || bytes.Equal(toCarol, oldRoute) {
		t.Fatal("D2 could not learn an independent route")
	}
	otherOffer := bytes.Clone(d2Offer)
	otherOffer[len(otherOffer)-1] ^= 1
	if carol.read(d2.pin, routeReply, otherOffer, opened) != nil ||
		d2.open(setupToD2, replyCapsule) != nil || d1.open(toD2, replyCapsule) != nil {
		t.Fatal("reply escaped its pending operation or recipient")
	}
	checkDirectExchange(t,
		&confirmation{local: d2, remote: carol.pin, in: toD2, out: reverse[1],
			transcript: join([]byte{0x82}, d2Offer, returned), secret: fresh()},
		&confirmation{local: carol, remote: d2.pin, in: toCarol, out: offered[2],
			transcript: join([]byte{0x82}, carolOffer, replyFields), secret: fresh()})
	return toD2, toCarol
}
