// SPDX-License-Identifier: MPL-2.0

package compatibility

import (
	"slices"
	"testing"
)

type trustDevice struct {
	management, approval deviceSigner
	keys                 [][]byte
	core                 []byte
	id, bundleHash       []byte
}

func newTrustDevice(t *testing.T, seed byte) trustDevice {
	t.Helper()
	d := trustDevice{management: newDeviceSigner(t, seed, seed+1), approval: newDeviceSigner(t, seed+2, seed+3)}
	d.keys = [][]byte{
		compositeBundle(t, d.management, 1), compositeBundle(t, d.approval, 2),
		array(cborUint(2), cborUint(1), bstr(fill(seed, 1216))), null,
	}
	d.id = deviceID(d.keys)
	d.core = bundleCore(d.id, d.keys)
	d.bundleHash = bstr(digest512(array(tstr("Pact/DeviceKeyBundle/1"), d.core)))
	return d
}

func (d trustDevice) signingHash(purpose uint64) []byte {
	return bstr(digest512(array(tstr("Pact/SigningBundle/1"), d.bundleHash, cborUint(purpose), d.keys[purpose-1])))
}

func signedPayload(t *testing.T, s deviceSigner, message []byte) []byte {
	t.Helper()
	return cborMap(cborUint(0), bstr(message), cborUint(1), bstr(s.signClassic(t, message, true)),
		cborUint(2), bstr(s.signQuantum(t, message, "")))
}

type trustHead struct {
	version uint64
	hash    []byte
}

func (h trustHead) item() []byte { return array(cborUint(h.version), h.hash) }

func endorsementMessage(d trustDevice, head trustHead, hash []byte) []byte {
	zero := bstr(make([]byte, 32))
	return signedObject(4, 1, d.signingHash(1), d.id, zero, zero, head.item(), array(cborUint(1), bstr(hash)))
}

func endorsement(t *testing.T, d trustDevice, head trustHead, event []byte) []byte {
	t.Helper()
	hash := digest512(array(tstr("Pact/TrustEvent/1"), event))
	return signedPayload(t, d.management, endorsementMessage(d, head, hash))
}

type trustEvent struct {
	kind, scope, version uint64
	previous, id         []byte
	affected             []byte
	management, approval uint64
	policy, binding      []byte
}

func (e trustEvent) body() []byte {
	return array(array(cborUint(e.kind), cborUint(e.scope), e.previous, cborUint(e.version), e.id, e.affected,
		array(cborUint(e.management), cborUint(e.approval)), e.policy), e.binding)
}

func eventEnvelope(event []byte, evidence []byte, endorsements ...[]byte) []byte {
	fields := [][]byte{cborUint(0), bstr(event), cborUint(1), array(endorsements...)}
	if evidence != nil {
		fields = append(fields, cborUint(2), bstr(evidence))
	}
	return cborMap(fields...)
}

func identityState(version uint64, policy []byte, devices []trustDevice, permissions [][2]uint64) []byte {
	entries := make([][]byte, len(devices))
	for i, d := range devices {
		entries[i] = array(d.id, d.bundleHash, cborUint(permissions[i][0]), cborUint(permissions[i][1]))
	}
	slices.SortFunc(entries, slices.Compare[[]byte])
	return array(tstr("Pact/TrustState/1"), array(cborUint(version), policy, bstr(make([]byte, 32)), array(entries...)))
}

func trustEventVectors(t *testing.T) []vector {
	t.Helper()
	a, b, c, n := newTrustDevice(t, 11), newTrustDevice(t, 21), newTrustDevice(t, 31), newTrustDevice(t, 41)
	devices := []trustDevice{a, b, c}
	permissions := [][2]uint64{{1, 1}, {1, 1}, {0, 2}}

	policy := array(tstr("Pact/TrustPolicy/1"), array(cborUint(1), cborUint(1)))
	policyOff := array(tstr("Pact/TrustPolicy/1"), array(cborUint(1), cborUint(0)))
	policyHash, policyOffHash := bstr(digest512(policy)), bstr(digest512(policyOff))
	state := identityState(1, policyHash, devices, permissions)
	stateOff := identityState(1, policyOffHash, devices, permissions)
	revoked := identityState(2, policyHash, devices, [][2]uint64{{1, 1}, {1, 1}, {0, 0}})
	head, after := trustHead{1, bstr(digest512(state))}, trustHead{2, bstr(digest512(revoked))}

	revocation := trustEvent{3, 0, 2, head.hash, id(0x71), c.bundleHash, 0, 0, policyHash, null}
	change := trustEvent{1, 0, 2, head.hash, id(0x72), c.bundleHash, 0, 1, policyHash, null}
	ofRevocation := endorsement(t, a, head, revocation.body())
	skipped := revocation
	skipped.version = 3
	back := trustEvent{1, 0, 3, after.hash, id(0x73), c.bundleHash, 0, 2, policyHash, null}
	ofB := trustEvent{3, 0, 2, head.hash, id(0x74), b.bundleHash, 0, 0, policyHash, null}

	member, admissionID := id(0x22), id(0x81)
	name := tstr("Second phone")
	transcript := array(tstr("Pact/Admission/1"), admissionID, member, a.bundleHash, n.bundleHash, head.hash,
		array(cborUint(0), cborUint(1)), name)
	admissionHash := bstr(digest512(transcript))
	challenge := fill(0x99, 32)
	message := func(kind, usage uint64, signer trustDevice, purpose uint64, body []byte) []byte {
		return signedObject(kind, usage, signer.signingHash(purpose), signer.id, member, bstr(make([]byte, 32)),
			head.item(), messagePayload(body))
	}
	confirmation := signedPayload(t, a.management, message(13, 1, a, 1, array(bstr(transcript), bstr(challenge))))
	possession := signedPayload(t, n.approval, message(14, 3, n, 2, array(admissionID, admissionHash, n.bundleHash)))
	acknowledgment := signedPayload(t, n.management, message(12, 1, n, 1,
		array(admissionID, admissionHash, a.bundleHash, n.bundleHash, cborUint(2), bstr(challenge))))
	evidence := array(bstr(n.core), bstr(transcript), bstr(possession), bstr(acknowledgment))
	admission := trustEvent{2, 0, 2, head.hash, id(0x75), n.bundleHash, 0, 1, policyHash, bstr(digest512(evidence))}
	wider := admission
	wider.approval = 2

	selfHash := digest512(array(tstr("Pact/SelfRevocation/1"), array(b.bundleHash)))
	selfMessage := endorsementMessage(b, head, selfHash)
	selfRevocation := signedPayload(t, b.management, selfMessage)
	zero := bstr(make([]byte, 32))
	addressed := signedObject(4, 1, b.signingHash(1), b.id, member, zero, head.item(), array(cborUint(1), bstr(selfHash)))

	finger := newDeviceSigner(t, 25, 26)
	biometric := compositeBundle(t, finger, 4)
	biometricHash := bstr(digest512(array(tstr("Pact/SigningBundle/1"), b.bundleHash, cborUint(4), biometric)))

	reserved := func(change func(*trustEvent)) []byte {
		e := revocation
		change(&e)
		return e.body()
	}

	return []vector{
		{"member", "value", fill(0x22, 32)},
		{"policy", "value", policy},
		{"policy without self-revocation", "value", policyOff},
		{"state", "value", state},
		{"state without self-revocation", "value", stateOff},
		{"state after the revocation", "value", revoked},
		{"core A", "value", a.core},
		{"core B", "value", b.core},
		{"core C", "value", c.core},
		{"core of the new device", "value", n.core},

		{"revocation", "ok", eventEnvelope(revocation.body(), nil, ofRevocation)},
		{"permission change", "ok", eventEnvelope(change.body(), nil, endorsement(t, a, head, change.body()))},
		{"revocation of B", "ok", eventEnvelope(ofB.body(), nil, endorsement(t, a, head, ofB.body()))},
		{"revocation endorsed by B", "ok", eventEnvelope(revocation.body(), nil, endorsement(t, b, head, revocation.body()))},
		{"revocation endorsed by A and B, for a contact without core B", "unverifiable",
			eventEnvelope(revocation.body(), nil, ofRevocation, endorsement(t, b, head, revocation.body()))},
		{"admission", "ok", eventEnvelope(admission.body(), evidence, endorsement(t, a, head, admission.body()))},

		{"endorsement without management permission", "invalid",
			eventEnvelope(ofB.body(), nil, endorsement(t, c, head, ofB.body()))},
		{"endorsement of another event", "invalid", eventEnvelope(change.body(), nil, ofRevocation)},
		{"skipped version", "stale", eventEnvelope(skipped.body(), nil, ofRevocation)},
		{"permissions after a revocation", "invalid", eventEnvelope(back.body(), nil, endorsement(t, a, after, back.body()))},
		{"admission with other permissions", "invalid",
			eventEnvelope(wider.body(), evidence, endorsement(t, a, head, wider.body()))},

		{"reserved scope", "malformed event", reserved(func(e *trustEvent) { e.scope = 1 })},
		{"reserved event type", "malformed event", reserved(func(e *trustEvent) { e.kind = 4 })},
		{"revocation that keeps a permission", "malformed event", reserved(func(e *trustEvent) { e.approval = 1 })},
		{"permission change to no permission", "malformed event", reserved(func(e *trustEvent) { e.kind = 1 })},
		{"event ID of zeros", "malformed event", reserved(func(e *trustEvent) { e.id = id(0) })},
		{"admission without evidence", "malformed event", reserved(func(e *trustEvent) {
			e.kind, e.approval = 2, 1
		})},
		{"revocation with evidence", "malformed event", reserved(func(e *trustEvent) { e.binding = hash(0x55) })},

		{"self-revocation", "ok", selfRevocation},
		{"self-revocation by the approval key", "invalid", signedPayload(t, b.approval, selfMessage)},
		{"self-revocation with a recipient", "malformed", signedPayload(t, b.management, addressed)},

		{"admission request", "ok", array(cborUint(1), cborUint(3), n.bundleHash, id(0x82), name)},
		{"admission request with a pairing role", "malformed request",
			array(cborUint(1), cborUint(2), n.bundleHash, id(0x82), name)},
		{"admission grant", "ok", array(cborUint(1), cborUint(4), admissionID, admissionHash, id(0x83))},
		{"admission transcript", "ok", transcript},
		{"admission of no permission", "malformed transcript", array(tstr("Pact/Admission/1"), admissionID, member,
			a.bundleHash, n.bundleHash, head.hash, array(cborUint(0), cborUint(0)), name)},
		{"admission of the admitting device", "malformed transcript", array(tstr("Pact/Admission/1"), admissionID,
			member, a.bundleHash, a.bundleHash, head.hash, array(cborUint(0), cborUint(1)), name)},
		{"admission challenge", "value", challenge},
		{"admission confirmation", "ok", confirmation},

		{"biometric bundle of B", "value", biometric},
		{"biometric bundle of B with its approval keys", "invalid", compositeBundle(t, b.approval, 4)},
		{"approval with the biometric key of B", "ok",
			signedPayload(t, finger, response(1, 4, biometricHash, b.id, head.item()))},
	}
}

func TestProtocolVectorsOfTrustEvents(t *testing.T) {
	values := trustEventVectors(t)
	for _, v := range values {
		if v.outcome == "ok" && !canonicalItem(v.bytes) {
			t.Fatalf("%s is not canonical", v.name)
		}
	}
	checkFile(t, "trust-events.txt", "Name, outcome and item of the trust events, the self-revocation, the admission and the biometric key.",
		render(values))
}
