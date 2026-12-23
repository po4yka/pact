// SPDX-License-Identifier: MPL-2.0

use super::{Pair, Reader, Rejected, Result, Writer, Zeroizing, digest};

const UPDATE: u64 = 3;
const MANAGEMENT: u64 = 1;
const LABEL: &str = "Pact/Trial/SignedObject/1";

pub(super) fn message(pair: &Pair, local: bool, body: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    let (a, b) = if local {
        (&pair.local, &pair.peer)
    } else {
        (&pair.peer, &pair.local)
    };
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(11)?;
    w.text(LABEL)?;
    for n in [1, 1, UPDATE, MANAGEMENT] {
        w.uint(n)?;
    }
    w.bytes(a.management_hash.as_bytes())?;
    w.bytes(a.endpoint.device.as_bytes())?;
    w.bytes(b.member.as_bytes())?;
    w.bytes(pair.relationship.as_bytes())?;
    w.array(2)?;
    w.uint(a.head.version.get())?;
    w.bytes(a.head.state_hash.as_bytes())?;
    w.array(3)?;
    w.uint(0)?;
    w.bytes(body)?;
    w.null()?;
    Ok(Zeroizing::new(w.finish()))
}

pub(super) fn body<'a>(pair: &Pair, incoming: &'a [u8]) -> Result<&'a [u8]> {
    let mut r = Reader::new(incoming);
    r.array(11)?;
    if r.text(LABEL.len())? != LABEL {
        return Err(Rejected);
    }
    for n in [1, 1, UPDATE, MANAGEMENT] {
        r.require(n)?;
    }
    for len in [64, 32, 32, 32] {
        r.bytes(len)?;
    }
    r.array(2)?;
    r.uint()?;
    r.bytes(64)?;
    r.array(3)?;
    r.require(0)?;
    let bytes = r.bytes(2048)?;
    r.null()?;
    r.finish()?;
    if message(pair, false, bytes)?.as_slice() != incoming {
        return Err(Rejected);
    }
    Ok(bytes)
}

pub(super) fn predecessor(pair: &Pair, local: bool) -> Result<[u8; 64]> {
    let endpoints = if local {
        [&pair.local, &pair.peer]
    } else {
        [&pair.peer, &pair.local]
    };
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(4)?;
    w.uint(2)?;
    w.bytes(pair.policy.as_bytes())?;
    for p in endpoints {
        w.array(6)?;
        w.bytes(p.endpoint.device.as_bytes())?;
        w.uint(p.endpoint.epoch.get())?;
        w.bytes(p.bundle.as_bytes())?;
        w.uint(p.generation)?;
        w.bytes(p.reference.as_bytes())?;
        w.bytes(p.response.as_bytes())?;
    }
    Ok(digest(&Zeroizing::new(w.finish())))
}

pub(super) fn proof(challenge_hash: [u8; 64], secret: &[u8]) -> Result<Zeroizing<Vec<u8>>> {
    if secret.len() != 32 {
        return Err(Rejected);
    }
    let mut w = Writer::with_cleanup(zeroize::Zeroize::zeroize);
    w.array(3)?;
    w.uint(3)?;
    w.bytes(&challenge_hash)?;
    w.bytes(&digest(secret))?;
    Ok(Zeroizing::new(w.finish()))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn proof_has_the_exact_three_field_encoding() {
        let actual = proof([11; 64], &[0; 32]).unwrap();
        let mut expected = vec![0x83, 3, 0x58, 0x40];
        expected.extend([11; 64]);
        expected.extend([0x58, 0x40]);
        expected.extend([
            0x50, 0x46, 0xad, 0xc1, 0xdb, 0xa8, 0x38, 0x86, 0x7b, 0x2b, 0xbb, 0xfd, 0xd0, 0xc3,
            0x42, 0x3e, 0x58, 0xb5, 0x79, 0x70, 0xb5, 0x26, 0x7a, 0x90, 0xf5, 0x79, 0x60, 0x92,
            0x4a, 0x87, 0xf1, 0x96, 0x0a, 0x6a, 0x85, 0xea, 0xa6, 0x42, 0xda, 0xc8, 0x35, 0x42,
            0x4b, 0x5d, 0x7c, 0x8d, 0x63, 0x7c, 0x00, 0x40, 0x8c, 0x7a, 0x73, 0xda, 0x67, 0x2b,
            0x7f, 0x49, 0x85, 0x21, 0x42, 0x0b, 0x6d, 0xd3,
        ]);
        assert_eq!(actual.as_slice(), expected);
        for bad in [31, 33] {
            assert!(proof([11; 64], &vec![0; bad]).is_err());
        }
    }
}
