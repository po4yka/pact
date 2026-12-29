// SPDX-License-Identifier: MPL-2.0

package compatibility

import (
	"bytes"
	"crypto"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/mldsa"
	"crypto/sha256"
	"crypto/sha512"
	"encoding/asn1"
	"encoding/hex"
	"flag"
	"math/big"
	"os"
	"slices"
	"strings"
	"testing"
)

var updateVectors = flag.Bool("update-vectors", false, "write protocol/vectors again")

const (
	vectorDir = "../../protocol/vectors/"
	issued    = 1_800_000_000
)

func fill(b byte, n int) []byte { return bytes.Repeat([]byte{b}, n) }

func array(items ...[]byte) []byte {
	return join(head(majorArray, uint64(len(items))), join(items...))
}

func cborMap(items ...[]byte) []byte {
	return join(head(majorMap, uint64(len(items)/2)), join(items...))
}

func digest512(item []byte) []byte {
	sum := sha512.Sum512(item)
	return sum[:]
}

func id(b byte) []byte { return bstr(fill(b, 32)) }

func hash(b byte) []byte { return bstr(fill(b, 64)) }

var null = []byte{0xf6}

type deviceSigner struct {
	classic *ecdsa.PrivateKey
	quantum *mldsa.PrivateKey
}

func newDeviceSigner(t *testing.T, scalar, seed byte) deviceSigner {
	t.Helper()
	classic, err := ecdsa.ParseRawPrivateKey(elliptic.P256(), fill(scalar, 32))
	if err != nil {
		t.Fatal(err)
	}
	quantum, err := mldsa.NewPrivateKey(mldsa.MLDSA87(), fill(seed, 32))
	if err != nil {
		t.Fatal(err)
	}
	return deviceSigner{classic, quantum}
}

func (s deviceSigner) publicKeys(t *testing.T) ([]byte, []byte) {
	t.Helper()
	classic, err := s.classic.PublicKey.Bytes()
	if err != nil {
		t.Fatal(err)
	}
	return classic, s.quantum.PublicKey().Bytes()
}

func (s deviceSigner) signClassic(t *testing.T, message []byte, low bool) []byte {
	t.Helper()
	sum := sha256.Sum256(message)
	der, err := s.classic.Sign(nil, sum[:], crypto.SHA256)
	if err != nil {
		t.Fatal(err)
	}
	var value struct{ R, S *big.Int }
	if _, err := asn1.Unmarshal(der, &value); err != nil {
		t.Fatal(err)
	}
	n := s.classic.Params().N
	isLow := value.S.Cmp(new(big.Int).Rsh(n, 1)) <= 0
	if isLow != low {
		value.S.Sub(n, value.S)
	}
	return join(value.R.FillBytes(make([]byte, 32)), value.S.FillBytes(make([]byte, 32)))
}

func (s deviceSigner) signQuantum(t *testing.T, message []byte, context string) []byte {
	t.Helper()
	signature, err := s.quantum.SignDeterministic(message, &mldsa.Options{Context: context})
	if err != nil {
		t.Fatal(err)
	}
	return signature
}

func compositeBundle(t *testing.T, s deviceSigner, purpose uint64) []byte {
	t.Helper()
	classic, quantum := s.publicKeys(t)
	return array(cborUint(1), bstr(classic), bstr(quantum), cborUint(purpose), cborUint(1))
}

func signedObject(kind, usage uint64, signer, device, recipient, relationship, trustHead, payload []byte) []byte {
	return array(tstr("Pact/SignedObject/1"), cborUint(1), cborUint(1), cborUint(kind), cborUint(usage),
		signer, device, recipient, relationship, trustHead, payload)
}

func messagePayload(body []byte) []byte { return array(cborUint(0), bstr(body), null) }

func requestFields(intent uint64, terms []byte) [][]byte {
	return [][]byte{
		cborUint(1), id(0x11), id(0x22), id(0x33), cborUint(7), id(0x44), hash(0x55), id(0x66),
		cborUint(intent), cborUint(1), terms, array(cborUint(1), cborUint(2)),
		cborUint(issued), cborUint(issued + 300), cborUint(1), cborUint(3), hash(0x77),
		cborUint(1), cborUint(2),
	}
}

func numbered(fields [][]byte) []byte {
	var items [][]byte
	for i, field := range fields {
		items = append(items, cborUint(uint64(i+1)), field)
	}
	return cborMap(items...)
}

func claimTerms(amount uint64, name string) []byte {
	return numbered([][]byte{
		id(0x44), cborUint(1), id(0x88), cborUint(amount), tstr("GEL"),
		numbered([][]byte{cborUint(1), tstr("GE29NB0000000101904917"), tstr(name)}),
		tstr("Rent for December"), cborUint(1),
	})
}

func requestParts(body []byte) [][]byte {
	return [][]byte{
		tstr("Pact/SignedObject/1"), cborUint(1), cborUint(1), cborUint(1), cborUint(2),
		hash(0x99), id(0x33), id(0x44), id(0x66), array(cborUint(4), hash(0xaa)), messagePayload(body),
	}
}

type vector struct {
	name, outcome string
	bytes         []byte
}

func requestVectors() []vector {
	empty := cborMap()
	check := numbered(requestFields(1, empty))
	body := func(field int, value []byte) []byte {
		fields := requestFields(1, empty)
		fields[field-1] = value
		return array(requestParts(numbered(fields))...)
	}
	object := func(index int, value []byte) []byte {
		parts := requestParts(check)
		parts[index] = value
		return array(parts...)
	}
	claim := func(amount uint64, name string) []byte {
		return array(requestParts(numbered(requestFields(2, claimTerms(amount, name))))...)
	}
	valid := array(requestParts(check)...)
	noHead := slices.Delete(requestParts(check), 9, 10)
	deferred := requestFields(1, empty)
	deferred[13], deferred[14] = cborUint(issued+86_400), cborUint(2)
	duplicate := join([]byte{check[0]}, []byte{1, 1}, check[1:])
	duplicate[0]++
	unknown := join(check, cborUint(20), cborUint(1))
	unknown[0]++
	swapped := requestFields(1, empty)
	reordered := []byte{check[0]}
	for _, i := range append([]int{1, 0}, seq(2, 19)...) {
		reordered = append(reordered, join(cborUint(uint64(i+1)), swapped[i])...)
	}
	action := numbered([][]byte{cborUint(1), tstr("Mia"), tstr("School gate"), tstr("2027-01-15 14:30")})
	target := numbered([][]byte{id(0x12), hash(0x13)})
	typed := func(intent uint64, terms []byte) []byte {
		return array(requestParts(numbered(requestFields(intent, terms)))...)
	}
	channel := func(value uint64) []byte { return numbered([][]byte{cborUint(value)}) }
	deferredCall := requestFields(7, channel(1))
	deferredCall[14] = cborUint(2)
	opinion := func(kind uint64, requester string) [][]byte {
		return [][]byte{
			cborUint(50_000), tstr("GEL"),
			numbered([][]byte{cborUint(kind), tstr("GE29NB0000000101904917"), tstr("Nino Beridze")}),
			tstr("Rent for December"), tstr(requester), cborUint(1),
		}
	}
	details := func(kind uint64, value string) []byte {
		return numbered([][]byte{cborUint(kind), tstr(value)})
	}
	deferredDetails := requestFields(8, details(1, "+995555000111"))
	deferredDetails[14] = cborUint(2)
	caller := opinion(1, "Caller from the bank")
	deferredOpinion := requestFields(9, numbered(caller))
	deferredOpinion[14] = cborUint(2)
	return []vector{
		{"contact check", "ok", valid},
		{"payment claim", "ok", claim(50_000, "Nino Beridze")},
		{"family action", "ok", array(requestParts(numbered(requestFields(3, action)))...)},
		{"device admission proposal", "ok", array(requestParts(numbered(requestFields(4, target)))...)},
		{"device revocation proposal", "ok", array(requestParts(numbered(requestFields(5, target)))...)},
		{"deferred contact check", "ok", array(requestParts(numbered(deferred))...)},
		{"recovery approval", "unsupported", array(requestParts(numbered(requestFields(6, empty)))...)},
		{"unknown label version", "malformed", object(0, tstr("Pact/SignedObject/2"))},
		{"label as bytes", "malformed", object(0, bstr([]byte("Pact/SignedObject/1")))},
		{"unknown protocol version", "malformed", object(1, cborUint(2))},
		{"encryption profile as the signature profile", "malformed", object(2, cborUint(2))},
		{"unassigned signature profile", "malformed", object(2, cborUint(9))},
		{"response message type", "malformed", object(3, cborUint(2))},
		{"management key usage", "malformed", object(4, cborUint(1))},
		{"short bundle hash", "malformed", object(5, bstr(fill(0x99, 63)))},
		{"different sender", "malformed", object(6, id(0x34))},
		{"different recipient", "malformed", object(7, id(0x45))},
		{"different relationship", "malformed", object(8, id(0x67))},
		{"trust head version zero", "malformed", object(9, array(cborUint(0), hash(0xaa)))},
		{"trust head without a hash", "malformed", object(9, array(cborUint(4)))},
		{"no trust head", "malformed", array(noHead...)},
		{"governing payload tag", "malformed", object(10, array(cborUint(1), bstr(check), null))},
		{"unexpected evidence binding", "malformed", object(10, array(cborUint(0), bstr(check), hash(0xbb)))},
		{"trailing byte", "malformed", join(valid, []byte{0})},
		{"nonminimal array length", "malformed", join([]byte{0x98, 0x0b}, valid[1:])},
		{"indefinite array", "malformed", join([]byte{0x9f}, valid[1:], []byte{0xff})},
		{"duplicate body key", "malformed", array(requestParts(duplicate)...)},
		{"unknown body key", "malformed", array(requestParts(unknown)...)},
		{"body keys out of order", "malformed", array(requestParts(reordered)...)},
		{"nonminimal body integer", "malformed", body(5, []byte{0x18, 7})},
		{"short request identifier", "malformed", body(2, bstr(fill(0x11, 31)))},
		{"deadline at the issue time", "malformed", body(14, cborUint(issued))},
		{"decisions out of order", "malformed", body(12, array(cborUint(2), cborUint(1)))},
		{"unknown freshness", "malformed", body(15, cborUint(3))},
		{"signature profile as the encryption profile", "malformed", body(19, cborUint(1))},
		{"floating point epoch", "malformed", body(5, []byte{0xf9, 0x47, 0})},
		{"tagged epoch", "malformed", body(5, []byte{0xc1, 7})},
		{"payment of zero", "malformed", claim(0, "Nino Beridze")},
		{"bidirectional control in a name", "malformed", claim(50_000, "Nino\u202eBeridze")},
		{"line break in a name", "malformed", claim(50_000, "Nino\nBeridze")},
		{"call check", "ok", typed(7, channel(1))},
		{"unknown call channel", "malformed", typed(7, channel(3))},
		{"call check without a channel", "malformed", typed(7, empty)},
		{"deferred call check", "malformed", array(requestParts(numbered(deferredCall))...)},
		{"phone number confirmation", "ok", typed(8, details(1, "+995555000111"))},
		{"account confirmation", "ok", typed(8, details(2, "GE29NB0000000101904917"))},
		{"deferred phone number confirmation", "ok", array(requestParts(numbered(deferredDetails))...)},
		{"unknown detail kind", "malformed", typed(8, details(3, "+995555000111"))},
		{"phone number without a plus", "malformed", typed(8, details(1, "995555000111"))},
		{"phone number above its limit", "malformed", typed(8, details(1, "+1234567890123456"))},
		{"account above its limit", "malformed", typed(8, details(2, strings.Repeat("1", 35)))},
		{"details without a value", "malformed", typed(8, numbered([][]byte{cborUint(1)}))},
		{"payment opinion", "ok", typed(9, numbered(caller))},
		{"deferred payment opinion", "ok", array(requestParts(numbered(deferredOpinion))...)},
		{"unknown beneficiary kind in an opinion", "malformed", typed(9, numbered(opinion(2, "Caller from the bank")))},
		{"claimed requester above its limit", "malformed", typed(9, numbered(opinion(1, strings.Repeat("a", 129))))},
		{"claimed requester with a final space", "malformed", typed(9, numbered(opinion(1, "Caller ")))},
		{"payment opinion without formatting rules", "malformed", typed(9, numbered(caller[:5]))},
	}
}

func seq(from, to int) []int {
	var out []int
	for i := from; i < to; i++ {
		out = append(out, i)
	}
	return out
}

func responseVectors() []vector {
	request := array(requestParts(numbered(requestFields(1, cborMap())))...)
	reply := func(decision, usage uint64, signer byte) []byte {
		body := numbered([][]byte{
			cborUint(1), id(0x11), id(0x22), bstr(digest512(request)), id(0x33), cborUint(7),
			id(0x08), cborUint(5), id(0x66), cborUint(decision), hash(0x77), cborUint(1), null,
		})
		return signedObject(2, usage, hash(signer), id(0x08), id(0x03), id(0x66),
			array(cborUint(4), hash(0xaa)), messagePayload(body))
	}
	return []vector{
		{"approve", "ok", reply(1, 2, 0x07)},
		{"decline", "ok", reply(2, 2, 0x07)},
		{"approve with the biometric key", "ok", reply(1, 4, 0x09)},
	}
}

func bundleKeys(t *testing.T, confirmation []byte) [][]byte {
	t.Helper()
	return [][]byte{
		compositeBundle(t, newDeviceSigner(t, 1, 2), 1), compositeBundle(t, newDeviceSigner(t, 3, 4), 2),
		array(cborUint(2), cborUint(1), bstr(fill(5, 1216))), confirmation,
	}
}

func deviceID(keys [][]byte) []byte {
	return bstr(digest512(array(slices.Concat([][]byte{tstr("Pact/DeviceId/1")}, keys)...))[:32])
}

func bundleCore(device []byte, keys [][]byte) []byte {
	return array(slices.Concat([][]byte{cborUint(1), device, cborUint(7)}, keys,
		[][]byte{array(cborUint(1), cborUint(2)), cborUint(1)})...)
}

func bundleVectors(t *testing.T) []vector {
	t.Helper()
	confirmation, _ := newDeviceSigner(t, 5, 6).publicKeys(t)
	keys := bundleKeys(t, bstr(confirmation))
	return []vector{
		{"confirmation key", "ok", bundleCore(deviceID(keys), keys)},
		{"device ID of another bundle", "malformed", bundleCore(deviceID(bundleKeys(t, null)), keys)},
	}
}

func itemVectors(t *testing.T) []vector {
	t.Helper()
	keys := bundleKeys(t, null)
	management, approval, device := keys[0], keys[1], deviceID(keys)
	core := bundleCore(device, keys)
	bundle := array(tstr("Pact/DeviceKeyBundle/1"), core)
	bundleHash := bstr(digest512(bundle))
	managementHash := array(tstr("Pact/SigningBundle/1"), bundleHash, cborUint(1), management)
	approvalHash := array(tstr("Pact/SigningBundle/1"), bundleHash, cborUint(2), approval)
	biometric := array(tstr("Pact/SigningBundle/1"), bundleHash, cborUint(4), compositeBundle(t, newDeviceSigner(t, 7, 8), 4))
	biometricHash := bstr(digest512(biometric))
	info := capsuleInfoInput(2, digest512(bundle), 1)

	identityPolicy := array(tstr("Pact/TrustPolicy/1"), array(cborUint(1), cborUint(1)))
	contactPolicy := array(tstr("Pact/RelationshipPolicy/1"), array(
		cborUint(1), array(cborUint(1), cborUint(2)), array(cborUint(1), cborUint(2)), cborUint(0)))
	state := func(version, approvalRight uint64) []byte {
		return array(tstr("Pact/TrustState/1"), array(
			cborUint(version), bstr(digest512(identityPolicy)), id(0),
			array(
				array(id(0x34), hash(0x35), cborUint(0), cborUint(approvalRight)),
				array(device, bundleHash, cborUint(1), cborUint(1)))))
	}
	before := bstr(digest512(state(2, 1)))
	event := array(tstr("Pact/TrustEvent/1"), array(array(
		cborUint(3), cborUint(0), before, cborUint(3), id(0x36), hash(0x35),
		array(cborUint(0), cborUint(0)), bstr(digest512(identityPolicy))), null))
	endorse := func(head, event []byte) []byte {
		return signedObject(4, 1, bstr(digest512(managementHash)), device, id(0), id(0),
			head, array(cborUint(1), bstr(digest512(event))))
	}
	selfRevocation := array(tstr("Pact/SelfRevocation/1"), array(bundleHash))

	offer := func(nonce, member, route byte, bundle []byte, name string, biometric []byte) []byte {
		return array(tstr("Pact/PairingOffer/1"), id(0x21), id(nonce), id(member), id(route), bundle, tstr(name), biometric)
	}
	transcript := array(tstr("Pact/Pairing/1"), id(0x21), id(0x23), id(0x24), bundleHash, hash(0x25),
		id(0x26), id(0x27), tstr("Anna's iPhone"), tstr("Boris Pixel"), id(0x66), id(0x28), id(0x29),
		array(cborUint(1), cborUint(2)), bstr(digest512(contactPolicy)), biometricHash, null)
	transcriptHash := bstr(digest512(transcript))
	initialState := array(tstr("Pact/TrustState/1"), array(
		cborUint(1), bstr(digest512(identityPolicy)), id(0),
		array(array(device, bundleHash, cborUint(1), cborUint(1)))))
	initial := array(cborUint(1), bstr(digest512(initialState)))
	pairing := func(kind, usage uint64, signer, body []byte) []byte {
		return signedObject(kind, usage, signer, device, id(0x27), id(0x66), initial, messagePayload(body))
	}
	items := []vector{
		{"device key bundle", "", bundle},
		{"management signing bundle", "", managementHash},
		{"approval signing bundle", "", approvalHash},
		{"biometric signing bundle", "", biometric},
		{"capsule info", "", info},
		{"identity policy", "", identityPolicy},
		{"relationship policy", "", contactPolicy},
		{"responder set", "", array(tstr("Pact/ResponderSet/1"), array(bundleHash))},
		{"trust state before revocation", "", state(2, 1)},
		{"trust state after revocation", "", state(3, 0)},
		{"revocation event", "", event},
		{"revocation endorsement", "", endorse(array(cborUint(2), before), event)},
		{"initial trust state", "", initialState},
		{"self-revocation", "", selfRevocation},
		{"self-revocation endorsement", "", endorse(initial, selfRevocation)},
		{"initiator pairing offer", "", offer(0x23, 0x26, 0x28, bundleHash, "Anna's iPhone", biometricHash)},
		{"responder pairing offer", "", offer(0x24, 0x27, 0x29, hash(0x25), "Boris Pixel", null)},
		{"pairing transcript", "", transcript},
		{"initiator pairing confirmation", "", pairing(13, 1, bstr(digest512(managementHash)),
			array(bstr(transcript), bstr(contactPolicy), cborUint(1), id(0x2a)))},
		{"initiator approval possession", "", pairing(14, 3, bstr(digest512(approvalHash)),
			array(id(0x21), transcriptHash, bundleHash))},
		{"initiator key acknowledgment", "", pairing(12, 1, bstr(digest512(managementHash)),
			array(id(0x21), transcriptHash, bundleHash, hash(0x25), cborUint(1), id(0x2b)))},
	}
	return append(items, admissionVectors(admissionInput{
		core, device, bundleHash, bstr(digest512(managementHash)), bstr(digest512(approvalHash)), bstr(digest512(identityPolicy)),
	})...)
}

type admissionInput struct {
	core, device, bundleHash, managementHash, approvalHash, policyHash []byte
}

func admissionVectors(in admissionInput) []vector {
	admitting := array(id(0x34), hash(0x35), cborUint(1), cborUint(1))
	state := func(version uint64, devices ...[]byte) []byte {
		return array(tstr("Pact/TrustState/1"), array(cborUint(version), in.policyHash, id(0), array(devices...)))
	}
	before := state(1, admitting)
	beforeHash := bstr(digest512(before))
	head := array(cborUint(1), beforeHash)
	permissions := array(cborUint(0), cborUint(1))
	transcript := array(tstr("Pact/Admission/1"), id(0x41), id(0x26), hash(0x35), in.bundleHash, beforeHash,
		permissions, tstr("Anna's tablet"))
	transcriptHash := bstr(digest512(transcript))
	message := func(kind, usage uint64, signer, device, body []byte) []byte {
		return signedObject(kind, usage, signer, device, id(0x26), id(0), head, messagePayload(body))
	}
	challenge := message(13, 1, hash(0x37), id(0x34), array(bstr(transcript), id(0x42)))
	possession := message(14, 3, in.approvalHash, in.device, array(id(0x41), transcriptHash, in.bundleHash))
	acknowledgment := message(12, 1, in.managementHash, in.device,
		array(id(0x41), transcriptHash, hash(0x35), in.bundleHash, cborUint(2), id(0x42)))
	payload := func(message []byte) []byte {
		return bstr(numbered0(bstr(message), bstr(fill(0x61, 64)), bstr(fill(0x62, 4627))))
	}
	evidence := array(bstr(in.core), bstr(transcript), payload(possession), payload(acknowledgment))
	event := array(tstr("Pact/TrustEvent/1"), array(array(
		cborUint(2), cborUint(0), beforeHash, cborUint(2), id(0x43), in.bundleHash, permissions, in.policyHash),
		bstr(digest512(evidence))))
	endorsement := signedObject(4, 1, hash(0x37), id(0x34), id(0), id(0), head,
		array(cborUint(1), bstr(digest512(event))))
	return []vector{
		{"trust state before admission", "", before},
		{"admission transcript", "", transcript},
		{"admission challenge", "", challenge},
		{"admission approval possession", "", possession},
		{"admission key acknowledgment", "", acknowledgment},
		{"admission evidence", "", evidence},
		{"admission event", "", event},
		{"admission endorsement", "", endorsement},
		{"trust state after admission", "", state(2, admitting, array(in.device, in.bundleHash, cborUint(0), cborUint(1)))},
	}
}

func numbered0(fields ...[]byte) []byte {
	var items [][]byte
	for i, field := range fields {
		items = append(items, cborUint(uint64(i)), field)
	}
	return cborMap(items...)
}

func render(vectors []vector) string {
	var out strings.Builder
	for _, v := range vectors {
		third := v.outcome
		if third == "" {
			third = hex.EncodeToString(digest512(v.bytes))
		}
		out.WriteString(v.name + "|" + third + "|" + hex.EncodeToString(v.bytes) + "\n")
	}
	return out.String()
}

func signatureVectors(t *testing.T) string {
	t.Helper()
	signer, other := newDeviceSigner(t, 1, 2), newDeviceSigner(t, 3, 4)
	message := array(requestParts(numbered(requestFields(1, cborMap())))...)
	parts := requestParts(numbered(requestFields(1, cborMap())))
	parts[9] = array(cborUint(5), hash(0xaa))
	changed := array(parts...)
	fields := requestFields(1, cborMap())
	fields[4] = cborUint(8)
	changedEpoch := array(requestParts(numbered(fields))...)
	order := signer.classic.Params().N.FillBytes(make([]byte, 32))
	valid := signer.signClassic(t, message, true)
	classicKey, quantumKey := signer.publicKeys(t)
	values := []vector{
		{"classic key", "value", classicKey},
		{"quantum key", "value", quantumKey},
		{"message", "value", message},
		{"changed message", "value", changed},
		{"message with a changed epoch", "value", changedEpoch},
		{"classic", "value", valid},
		{"classic with r out of range", "value", join(order, valid[32:])},
		{"classic high s", "value", signer.signClassic(t, message, false)},
		{"classic other key", "value", other.signClassic(t, message, true)},
		{"classic zero", "value", make([]byte, 64)},
		{"quantum", "value", signer.signQuantum(t, message, "")},
		{"quantum other key", "value", other.signQuantum(t, message, "")},
		{"quantum with context", "value", signer.signQuantum(t, message, "Pact-Sign-1")},
	}
	return render(values) + strings.Join([]string{
		"both signatures|ok|message,classic,quantum",
		"changed trust head|invalid|changed message,classic,quantum",
		"changed request field|invalid|message with a changed epoch,classic,quantum",
		"r out of range|invalid|message,classic with r out of range,quantum",
		"high s|invalid|message,classic high s,quantum",
		"zero classical signature|invalid|message,classic zero,quantum",
		"classical signature of another key|invalid|message,classic other key,quantum",
		"post-quantum signature of another key|invalid|message,classic,quantum other key",
		"post-quantum signature with a context|invalid|message,classic,quantum with context",
		"no classical signature|malformed|message,,quantum",
		"no post-quantum signature|malformed|message,classic,",
		"swapped signatures|malformed|message,quantum,classic",
	}, "\n") + "\n"
}

func checkFile(t *testing.T, name, header, content string) {
	t.Helper()
	content = "# SPDX-License-" + "Identifier: MPL-2.0\n# " + header + "\n" + content
	if *updateVectors {
		if err := os.WriteFile(vectorDir+name, []byte(content), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	stored, err := os.ReadFile(vectorDir + name)
	if err != nil {
		t.Fatal(err)
	}
	if string(stored) != content {
		t.Fatalf("%s differs from the schema construction", name)
	}
}

func TestProtocolVectors(t *testing.T) {
	requests, responses, bundles, items := requestVectors(), responseVectors(), bundleVectors(t), itemVectors(t)
	for _, v := range slices.Concat(requests[:6], responses, bundles, items) {
		if !canonicalItem(v.bytes) {
			t.Fatalf("%s is not canonical", v.name)
		}
	}
	checkFile(t, "signed-request.txt", "Name, decoder outcome and ToBeSigned.", render(requests))
	checkFile(t, "signed-response.txt", "Name, decoder outcome and ToBeSigned.", render(responses))
	checkFile(t, "key-bundle.txt", "Name, verifier outcome and DeviceKeyBundleCore.", render(bundles))
	checkFile(t, "items.txt", "Name, SHA-512 of the item and exact canonical item.", render(items))
	checkFile(t, "signatures.txt", "Named values, then cases: name, outcome and message, P-256 and ML-DSA-87 values.",
		signatureVectors(t))
}

func TestSignatureVectors(t *testing.T) {
	stored, err := os.ReadFile(vectorDir + "signatures.txt")
	if err != nil {
		t.Fatal(err)
	}
	values, cases := map[string][]byte{"": nil}, 0
	for line := range strings.Lines(string(stored)) {
		if strings.HasPrefix(line, "#") {
			continue
		}
		row := strings.Split(strings.TrimSpace(line), "|")
		if row[1] == "value" {
			values[row[0]] = mustHex(t, row[2])
			continue
		}
		cases++
		input := strings.Split(row[2], ",")
		valid := verifyBoth(t, values["classic key"], values["quantum key"],
			values[input[0]], values[input[1]], values[input[2]])
		if valid != (row[1] == "ok") {
			t.Errorf("%s: valid = %t", row[0], valid)
		}
	}
	if cases != 12 {
		t.Fatalf("%d cases", cases)
	}
}

func verifyBoth(t *testing.T, classicKey, quantumKey, message, classic, quantum []byte) bool {
	t.Helper()
	key, err := ecdsa.ParseUncompressedPublicKey(elliptic.P256(), classicKey)
	if err != nil {
		t.Fatal(err)
	}
	public, err := mldsa.NewPublicKey(mldsa.MLDSA87(), quantumKey)
	if err != nil {
		t.Fatal(err)
	}
	if len(classic) != 64 {
		return false
	}
	r, s := new(big.Int).SetBytes(classic[:32]), new(big.Int).SetBytes(classic[32:])
	sum := sha256.Sum256(message)
	low := s.Cmp(new(big.Int).Rsh(key.Params().N, 1)) <= 0
	return low && ecdsa.Verify(key, sum[:], r, s) && mldsa.Verify(public, message, quantum, nil) == nil
}
