// SPDX-License-Identifier: MPL-2.0

//! The rows of `protocol/vectors/remote-pairing.txt` through the release code.

use pact_crypto::vault::digest;
use pact_trust::Reading;

use super::*;
use crate::request::tests::hex;

const VECTORS: &str = include_str!("../../../../../protocol/vectors/remote-pairing.txt");
const PAIRING: PairingId = PairingId::from_bytes([0x21; 32]);

/// The name after `prefix`, the outcome and the data of each row of a group.
fn rows(prefix: &str, count: usize) -> Vec<[&'static str; 3]> {
    let rows: Vec<[&str; 3]> = VECTORS
        .lines()
        .filter_map(|line| line.strip_prefix(prefix))
        .map(|line| line.split('|').collect::<Vec<_>>().try_into().unwrap())
        .collect();
    assert_eq!(rows.len(), count, "{prefix}");
    rows
}

fn row(name: &str) -> Vec<u8> {
    let data = VECTORS
        .lines()
        .find_map(|line| line.strip_prefix(name)?.strip_prefix('|'))
        .unwrap();
    hex(data.split_once('|').unwrap().1)
}

fn expected(outcome: &str) -> Result<(), ErrorCategory> {
    match outcome {
        "ok" => Ok(()),
        "malformed" => Err(MALFORMED),
        "invalid" => Err(INVALID),
        _ => unreachable!("unknown outcome"),
    }
}

fn package(name: &str) -> Package {
    match File::decode(&row(name)).unwrap() {
        File::Offer(_, package) => package,
        _ => unreachable!("not an offer file"),
    }
}

fn text(name: &str, own: Role) -> Commitment {
    Commitment::from_text(own, core::str::from_utf8(&row(name)).unwrap()).unwrap()
}

fn anna_commitment() -> Commitment {
    text("text to the responder: commitment", Role::Responder)
}

fn boris_commitment() -> Commitment {
    text("text to the initiator: commitment", Role::Initiator)
}

/// The commitment of the initiator without a biometric bundle.
fn plain_commitment() -> Commitment {
    let name = "text to the responder: commitment to another offer";
    text(name, Role::Responder)
}

fn party(file: &str, commitment: &Commitment) -> Party {
    Party::receive(DOMAIN, commitment, &package(file)).unwrap()
}

fn anna() -> Party {
    party("file initiator offer", &anna_commitment())
}

fn plain() -> Party {
    let file = "file initiator offer without a biometric bundle";
    party(file, &plain_commitment())
}

fn boris() -> Party {
    party("file responder offer", &boris_commitment())
}

fn policy_of(intents: &[u64], deferred: &[u64]) -> RelationshipPolicy {
    RelationshipPolicy::new(PolicyVersion::new(1), intents, deferred, false).unwrap()
}

/// A responder takes the `pairing_id` from the initiator, so only the
/// initiator compares it with its own.
#[test]
fn each_text_has_its_outcome() {
    for [name, outcome, data] in rows("text ", 26) {
        let (own, file) = match name.split_once(": ").unwrap().0 {
            "to the responder" => (Role::Responder, "file initiator offer"),
            "to the initiator" => (Role::Initiator, "file responder offer"),
            _ => unreachable!("unknown reader"),
        };
        let message = hex(data);
        let message = core::str::from_utf8(&message).unwrap();
        let result = Commitment::from_text(own, message).and_then(|commitment| {
            if own == Role::Initiator {
                commitment.refuse_other(PAIRING, None)?;
            }
            Party::receive(DOMAIN, &commitment, &package(file)).map(drop)
        });
        assert_eq!(result, expected(outcome), "{name}");
    }
}

#[test]
fn the_texts_are_reproduced_and_a_second_one_is_refused() {
    for (party, role, name) in [
        (anna(), Role::Initiator, "text to the responder: commitment"),
        (
            boris(),
            Role::Responder,
            "text to the initiator: commitment",
        ),
    ] {
        let commitment = party.commitment(role).unwrap();
        assert_eq!(commitment.text().unwrap().as_bytes(), row(name));
        let in_person = commitment.encode().unwrap();
        assert_eq!(Commitment::decode(&in_person), Ok(commitment));
        let remote = commitment.encode_on(Path::Remote).unwrap();
        assert_eq!(Commitment::decode(&remote), Err(MALFORMED));
    }
    let first = anna_commitment();
    let second = plain_commitment();
    assert_eq!(first.refuse_other(PAIRING, Some(&first)), Ok(()));
    assert_eq!(second.refuse_other(PAIRING, Some(&first)), Err(INVALID));
    let another = PairingId::from_bytes([0x22; 32]);
    assert_eq!(first.refuse_other(another, None), Err(INVALID));
    assert_eq!(first.refuse_used(&[another]), Ok(()));
    assert_eq!(first.refuse_used(&[another, PAIRING]), Err(INVALID));
}

#[test]
fn a_device_refuses_a_file_of_its_own_role() {
    for (name, sender) in [
        ("file initiator offer", Role::Initiator),
        ("file responder offer", Role::Responder),
        ("file confirmation", Role::Initiator),
        ("file answer", Role::Responder),
        ("file acknowledgment", Role::Initiator),
    ] {
        let bytes = row(name);
        let received = File::from_peer(sender.peer(), &bytes);
        assert_eq!(received, File::decode(&bytes), "{name}");
        assert_eq!(File::from_peer(sender, &bytes), Err(INVALID), "{name}");
    }
}

#[test]
fn each_file_has_its_outcome() {
    for [name, outcome, data] in rows("file ", 22) {
        let bytes = hex(data);
        let result = File::decode(&bytes).and_then(|file| {
            assert_eq!(file.encode().unwrap(), bytes, "{name}");
            let File::Offer(role, package) = file else {
                return Ok(());
            };
            let commitment = match (name, role) {
                ("with short items", _) => return Ok(()),
                ("initiator offer without a biometric bundle" | "with another bundle core", _) => {
                    plain_commitment()
                }
                (_, Role::Initiator) => anna_commitment(),
                (_, Role::Responder) => boris_commitment(),
            };
            Party::receive(DOMAIN, &commitment, &package).map(drop)
        });
        assert_eq!(result, expected(outcome), "{name}");
    }
}

/// The head of the file, the kind, the item array and the head of the item take
/// 7 bytes.
#[test]
fn a_file_has_at_most_32_kib() {
    let largest = File::MAX_LEN - 7;
    let file = File::Acknowledgment([vec![0; largest]]);
    let mut bytes = file.encode().unwrap();
    assert_eq!(bytes.len(), File::MAX_LEN);
    assert_eq!(File::decode(&bytes), Ok(file));
    let over = File::Acknowledgment([vec![0; largest + 1]]);
    assert_eq!(over.encode(), Err(MALFORMED));
    bytes[6] += 1;
    bytes.push(0);
    assert_eq!(File::decode(&bytes), Err(MALFORMED));
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn the_transcripts_and_the_messages_are_reproduced() {
    let narrow = || policy_of(&[1, 2], &[1, 2]);
    let widest = || policy_of(&[1, 2, 7, 8, 9], &[1, 2, 8, 9]);
    let cases = [
        (Role::Initiator, anna(), boris(), narrow(), "initiator "),
        (Role::Responder, boris(), anna(), narrow(), "responder "),
        (
            Role::Initiator,
            plain(),
            boris(),
            widest(),
            "initiator without a biometric bundle: ",
        ),
    ];
    for (role, own, peer, policy, prefix) in cases {
        let transcript = if prefix.ends_with(": ") {
            "transcript without a biometric bundle"
        } else {
            "transcript"
        };
        let exchange = Exchange::remote(role, own, peer, relationship(), policy).unwrap();
        assert_eq!(exchange.transcript(), row(transcript), "{prefix}");
        let [sent, received] = match role {
            Role::Initiator => [0x2a, 0x2b],
            Role::Responder => [0x2b, 0x2a],
        };
        let messages = [
            ("confirmation", exchange.confirmation(&challenge(sent))),
            ("possession", exchange.possession()),
            (
                "acknowledgment",
                exchange.acknowledgment(&challenge(received)),
            ),
        ];
        for (kind, message) in messages {
            let name = format!("{prefix}{kind}");
            assert_eq!(*message.unwrap(), row(&name), "{name}");
        }
    }
}

#[test]
#[cfg_attr(miri, ignore = "Miri runs ML-DSA-87 too slowly")]
fn a_responder_refuses_each_refused_confirmation() {
    let used = [RelationshipId::from_bytes([0x67; 32])];
    let mut contact = contact(&anna());
    contact.relationship = RelationshipId::from_bytes([0x68; 32]);
    let open = |message: &[u8]| {
        let signed = Signed::new(message, &Keys(0x10));
        let (exchange, _) = Exchange::respond_remote(boris(), anna(), &signed.payload())?;
        refuse_used_relationship(
            exchange.relationship(),
            &used,
            core::slice::from_ref(&contact),
        )
    };
    let accepted = row("initiator confirmation");
    assert_eq!(open(&accepted), Ok(()));
    for [name, outcome, data] in rows("refused confirmation: ", 9) {
        assert_eq!(open(&hex(data)), expected(outcome), "{name}");
    }
    let signed = Signed::new(&accepted, &Keys(0x10));
    let in_person = Exchange::respond(boris(), anna(), &signed.payload());
    assert_eq!(in_person.map(drop), Err(MALFORMED));
}

#[test]
fn an_initiator_does_not_sign_a_policy_outside_the_remote_types() {
    for intents in [&[1, 3][..], &[1, 4], &[1, 5], &[2]] {
        let policy = policy_of(intents, &[]);
        let exchange = Exchange::remote(Role::Initiator, anna(), boris(), relationship(), policy);
        assert_eq!(exchange.map(drop), Err(INVALID), "{intents:?}");
    }
}

/// The stored values of the contact of the first pairing with `peer`.
fn contact(peer: &Party) -> KnownDevice {
    KnownDevice {
        member: peer.offer().member,
        device: peer.bundle().device,
        bundle_hash: peer.offer().bundle,
        bundle: peer.bundle().clone(),
        biometric: peer.biometric().cloned(),
        relationship: relationship(),
        routes: [peer.offer().route, RoutingReference::from_bytes([0x29; 32])],
        state: peer.head().state_hash,
        active: true,
    }
}

/// A meeting permits each row. Thus each refusal is a remote rule.
#[test]
fn a_later_remote_pairing_keeps_to_the_stored_contact() {
    let first = anna();
    let known = [contact(&first)];
    let member = first.offer().member;
    for [name, outcome, data] in rows("contact ", 6) {
        let File::Offer(_, package) = File::decode(&hex(data)).unwrap() else {
            unreachable!("not an offer file");
        };
        let commitment = Commitment {
            role: Role::Initiator,
            pairing: Offer::decode(DOMAIN, &package.offer).unwrap().pairing,
            offer_hash: digest(&package.offer),
        };
        let peer = Party::receive(DOMAIN, &commitment, &package).unwrap();
        let mut state = first.state().clone();
        state.version = TrustStateVersion::new(2).unwrap();
        state.devices.push(DeviceEntry {
            device: peer.bundle().device,
            bundle: peer.offer().bundle,
            ..state.devices[0]
        });
        state.devices.sort_by_key(|entry| *entry.device.as_bytes());
        let action = if name.starts_with("change ") {
            Action::ChangeRelationship {
                member,
                device: first.bundle().device,
            }
        } else if name.starts_with("added phone") {
            Action::AddDevice {
                member,
                state: &state,
            }
        } else {
            Action::ReplaceContact { member }
        };
        assert_eq!(action.check(&peer, &known), Ok(()), "{name}");
        let remote = action.check_remote(&peer, &known, Path::Remote);
        assert_eq!(remote, expected(outcome), "{name}");
        let met = action.check_remote(&peer, &known, Path::InPerson);
        assert_eq!(met, Err(INVALID), "{name}");
        if name.starts_with("added phone") {
            let not_admitted = Action::AddDevice {
                member,
                state: first.state(),
            };
            let result = not_admitted.check_remote(&peer, &known, Path::Remote);
            assert_eq!(result, Err(INVALID), "{name}");
        }
    }
}

/// The contact checks after a pairing that only one phone completed. The same
/// phone comes back with the stored values as a change, and never as a new
/// contact. After the user ended the trust, no action accepts it.
#[test]
fn a_lost_acknowledgment_has_a_way_back() {
    let first = anna();
    let mut known = [contact(&first)];
    let change = Action::ChangeRelationship {
        member: first.offer().member,
        device: first.bundle().device,
    };
    let package = package("contact change with the stored values");
    let commitment = Commitment {
        role: Role::Initiator,
        pairing: Offer::decode(DOMAIN, &package.offer).unwrap().pairing,
        offer_hash: digest(&package.offer),
    };
    let again = Party::receive(DOMAIN, &commitment, &package).unwrap();
    let new = Action::NewContact;
    assert_eq!(change.check_remote(&again, &known, Path::Remote), Ok(()));
    assert_eq!(new.check_remote(&again, &[], Path::Remote), Ok(()));
    assert_eq!(new.check_remote(&again, &known, Path::Remote), Err(INVALID));
    known[0].active = false;
    for action in [new, change] {
        let result = action.check_remote(&again, &known, Path::Remote);
        assert_eq!(result, Err(INVALID), "{action:?}");
    }
}

#[test]
fn each_exchange_end_has_its_outcome() {
    for [name, outcome, data] in rows("end ", 11) {
        let values: Vec<u64> = data.split(',').map(|v| v.parse().unwrap()).collect();
        let [utc, elapsed, boot, last, now_utc, now_elapsed, now_boot] = values.try_into().unwrap();
        let reading = |utc, elapsed, boot: u64| Reading {
            utc,
            elapsed,
            boot: [u8::try_from(boot).unwrap(); 32],
        };
        let created = reading(utc, elapsed, boot);
        let now = reading(now_utc, now_elapsed, now_boot);
        let ended = match outcome {
            "open" => false,
            "ended" => true,
            _ => unreachable!("unknown outcome"),
        };
        assert_eq!(exchange_ended(created, last, now), ended, "{name}");
    }
}
