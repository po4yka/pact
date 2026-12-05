// SPDX-License-Identifier: MPL-2.0

use super::Prompt;
use p256::ecdsa::{Signature, SigningKey, signature::Signer};
use pact_crypto::signature::P256PublicKey;

fn key() -> (SigningKey, P256PublicKey) {
    let signer = SigningKey::from_slice(&[0x11; 32]).unwrap();
    let public =
        P256PublicKey::from_bytes(signer.verifying_key().to_sec1_point(false).as_bytes()).unwrap();
    (signer, public)
}

#[test]
fn authenticates_original_system_bytes_without_reordering() {
    let (signer, public) = key();
    let original = b"\xa2\x66prompt\x62OK\x65extra\x41!";
    let reordered = b"\xa2\x65extra\x41!\x66prompt\x62OK";
    let expected = Prompt {
        text: "OK".to_owned(),
        extra: b"!".to_vec(),
    };
    let signature: Signature = signer.sign(original);
    let der = signature.to_der();
    assert!(expected.verify(&public, original, der.as_bytes()).is_ok());
    assert!(expected.verify(&public, reordered, der.as_bytes()).is_err());
    let other: Signature = signer.sign(reordered);
    assert!(
        expected
            .verify(&public, reordered, other.to_der().as_bytes())
            .is_ok()
    );
}

#[test]
fn even_valid_signatures_cannot_change_the_prompt_or_extra_data() {
    let (signer, public) = key();
    let expected = Prompt {
        text: "OK".to_owned(),
        extra: b"!".to_vec(),
    };
    for invalid in [
        b"\xa2\x66prompt\x62NO\x65extra\x41!".as_slice(),
        b"\xa2\x66prompt\x62OK\x65extra\x41?",
        b"\xa2\x66prompt\x62OK\x66prompt\x62OK",
        b"\xa2\x66prompt\x62OK\x65extra\x41!\x00",
    ] {
        let signature: Signature = signer.sign(invalid);
        assert!(
            expected
                .verify(&public, invalid, signature.to_der().as_bytes())
                .is_err()
        );
    }
}
