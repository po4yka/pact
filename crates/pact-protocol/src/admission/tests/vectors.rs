// SPDX-License-Identifier: MPL-2.0

//! The release codecs against each row of the vectors, and against the items of `items.txt`.

use super::*;

#[test]
#[cfg_attr(miri, ignore = "Miri reads the vector file too slowly")]
fn the_codecs_reproduce_or_refuse_each_row() {
    for (name, outcome, bytes) in rows() {
        let refused = Some(ErrorCategory::MalformedInput);
        match outcome {
            "malformed event" => assert_eq!(TrustEvent::decode(&bytes).err(), refused, "{name}"),
            "malformed transcript" => {
                assert_eq!(Transcript::decode(DOMAIN, &bytes).err(), refused, "{name}");
            }
            "malformed request" => assert_eq!(Request::decode(&bytes).err(), refused, "{name}"),
            "malformed" => {
                assert_eq!(
                    SelfRevocation::decode(DOMAIN, &bytes).err(),
                    refused,
                    "{name}"
                );
            }
            // The tests of the events and of the sequence have these rows.
            "ok" | "value" | "invalid" | "stale" => {}
            other => panic!("unknown outcome {other} of {name}"),
        }
    }
    for name in [
        "state",
        "state without self-revocation",
        "state after the revocation",
    ] {
        assert_eq!(state(name).encode(DOMAIN).unwrap(), item(name));
    }
    assert_eq!(policy().encode(DOMAIN).unwrap(), item("policy"));
    let request = Request::decode(&item("admission request")).unwrap();
    assert_eq!(request.encode().unwrap(), item("admission request"));
    let grant = Grant::decode(&item("admission grant")).unwrap();
    assert_eq!(grant.encode().unwrap(), item("admission grant"));
    let transcript = Transcript::decode(DOMAIN, &item("admission transcript")).unwrap();
    assert_eq!(
        transcript.encode(DOMAIN).unwrap(),
        item("admission transcript")
    );
    for name in ["revocation", "admission"] {
        let envelope = Envelope::decode(&item(name)).unwrap();
        assert_eq!(envelope.encode().unwrap(), item(name));
    }
    let open = self_revocation("self-revocation");
    assert_eq!(open.encode().unwrap(), item("self-revocation"));
}

/// One item of `items.txt`.
fn earlier(name: &str) -> Vec<u8> {
    row(ITEMS, name)
}

/// The items of `items.txt`, which the Go test built without the release code. They have no real signature.
#[test]
#[cfg_attr(miri, ignore = "Miri reads the key bundle too slowly")]
fn the_release_codecs_give_the_bytes_of_the_earlier_items() {
    let unlabelled = |name: &str, label: &str| {
        let mut w = Writer::default();
        w.array(2).unwrap();
        w.text(label).unwrap();
        earlier(name)
            .strip_prefix(w.finish().as_slice())
            .unwrap()
            .to_vec()
    };
    let head = |name: &str| {
        let state = TrustState::decode(DOMAIN, &earlier(name)).unwrap();
        (state.version, state.hash(DOMAIN).unwrap())
    };
    let event = |name: &str| {
        let body = unlabelled(name, "Pact/TrustEvent/1");
        let event = TrustEvent::decode(&body).unwrap();
        assert_eq!(event.encode().unwrap(), body);
        event
    };
    let admitted = event("admission event").evidence;
    let core_bytes = unlabelled("device key bundle", "Pact/DeviceKeyBundle/1");
    let core = DeviceKeyBundle::decode(&core_bytes).unwrap();

    let revocation = event("revocation event").hash(DOMAIN).unwrap();
    assert_eq!(
        endorsement_input(
            DOMAIN,
            &core,
            head("trust state before revocation"),
            &revocation
        ),
        Ok(earlier("revocation endorsement"))
    );
    assert_eq!(
        revocation_hash(DOMAIN, core.hash(DOMAIN).unwrap()),
        Ok(digest(&earlier("self-revocation")))
    );
    assert_eq!(
        self_revocation_input(DOMAIN, &core, head("initial trust state")),
        Ok(earlier("self-revocation endorsement"))
    );

    let bytes = earlier("admission transcript");
    let transcript = Transcript::decode(DOMAIN, &bytes).unwrap();
    assert_eq!(transcript.encode(DOMAIN).unwrap(), bytes);
    let evidence = earlier("admission evidence");
    assert_eq!(admitted, Some(digest(&evidence)));
    check_evidence(&evidence, &core_bytes, &bytes);
}

/// The evidence has the core, the transcript and the two signed messages.
fn check_evidence(evidence: &[u8], core: &[u8], transcript: &[u8]) {
    let mut r = Reader::new(evidence);
    r.array(4).unwrap();
    assert_eq!(r.bytes(DeviceKeyBundle::MAX_LEN).unwrap(), core);
    assert_eq!(r.bytes(Transcript::MAX_LEN).unwrap(), transcript);
    for _ in 0..2 {
        Signed::decode(r.bytes(Signed::MAX_LEN).unwrap()).unwrap();
    }
    r.finish().unwrap();
}
