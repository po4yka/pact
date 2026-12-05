// SPDX-License-Identifier: MPL-2.0

use std::collections::BTreeMap;

use der::{
    Decode, Reader, SliceReader, Tag, TagNumber, Tagged,
    asn1::{AnyRef, BitStringRef, GeneralizedTime, ObjectIdentifier, UtcTime},
};
use pact_crypto::signature::P256PublicKey;

use super::{Check, INVALID, invalid, read, sequence};

const ATTESTATION: ObjectIdentifier = ObjectIdentifier::new_unwrap("1.3.6.1.4.1.11129.2.1.17");
const PROVISIONING: ObjectIdentifier = ObjectIdentifier::new_unwrap("1.3.6.1.4.1.11129.2.1.30");
const KEY_USAGE: ObjectIdentifier = ObjectIdentifier::new_unwrap("2.5.29.15");
const EXTENDED_USAGE: ObjectIdentifier = ObjectIdentifier::new_unwrap("2.5.29.37");
const EC_PUBLIC_KEY: ObjectIdentifier = ObjectIdentifier::new_unwrap("1.2.840.10045.2.1");
const P256: ObjectIdentifier = ObjectIdentifier::new_unwrap("1.2.840.10045.3.1.7");

pub(super) struct Fields<'a> {
    pub expires: u64,
    pub serial: &'a [u8],
    pub attestation: Option<&'a [u8]>,
    pub provisioning: bool,
}

pub(super) fn fields(bytes: &[u8], now: u64, leaf: bool) -> Check<Fields<'_>> {
    let mut cert = sequence(bytes)?;
    let mut tbs = SliceReader::new(read(&mut cert, Tag::Sequence)?).map_err(invalid)?;
    if read(&mut tbs, TagNumber(0).context_specific(true))? != [2, 1, 2] {
        return Err(INVALID);
    }
    let serial = read(&mut tbs, Tag::Integer)?;
    read(&mut tbs, Tag::Sequence)?;
    read(&mut tbs, Tag::Sequence)?;
    let mut validity = SliceReader::new(read(&mut tbs, Tag::Sequence)?).map_err(invalid)?;
    let start = time(&mut validity)?;
    let expires = time(&mut validity)?;
    if now < start || now >= expires {
        return Err(INVALID);
    }
    validity.finish().map_err(invalid)?;
    read(&mut tbs, Tag::Sequence)?;
    read(&mut tbs, Tag::Sequence)?;
    let extensions = extensions(read(&mut tbs, TagNumber(3).context_specific(true))?)?;
    tbs.finish().map_err(invalid)?;
    let usage =
        BitStringRef::from_der(extensions.get(&KEY_USAGE).ok_or(INVALID)?).map_err(invalid)?;
    if extensions.contains_key(&EXTENDED_USAGE) {
        return Err(INVALID);
    }
    if leaf {
        if usage.raw_bytes() != [0x80] {
            return Err(INVALID);
        }
    } else if usage.get(5) != Some(true) {
        return Err(INVALID);
    }
    Ok(Fields {
        expires,
        serial,
        attestation: extensions.get(&ATTESTATION).copied(),
        provisioning: extensions.contains_key(&PROVISIONING),
    })
}

fn time(reader: &mut SliceReader<'_>) -> Check<u64> {
    let value: AnyRef<'_> = reader.decode().map_err(invalid)?;
    let duration = match value.tag() {
        Tag::UtcTime => value
            .decode_as::<UtcTime>()
            .map_err(invalid)?
            .to_unix_duration(),
        Tag::GeneralizedTime => value
            .decode_as::<GeneralizedTime>()
            .map_err(invalid)?
            .to_unix_duration(),
        _ => return Err(INVALID),
    };
    Ok(duration.as_secs())
}

fn extensions(bytes: &[u8]) -> Check<BTreeMap<ObjectIdentifier, &[u8]>> {
    let mut list = sequence(bytes)?;
    let mut seen = BTreeMap::new();
    while !list.is_finished() {
        if seen.len() >= 32 {
            return Err(INVALID);
        }
        let mut item = SliceReader::new(read(&mut list, Tag::Sequence)?).map_err(invalid)?;
        let id: ObjectIdentifier = item.decode().map_err(invalid)?;
        if Tag::peek(&item).map_err(invalid)? == Tag::Boolean {
            let _: bool = item.decode().map_err(invalid)?;
        }
        let data = read(&mut item, Tag::OctetString)?;
        item.finish().map_err(invalid)?;
        if seen.insert(id, data).is_some() {
            return Err(INVALID);
        }
    }
    Ok(seen)
}

pub(super) fn confirmation_key(spki: &[u8]) -> Check<[u8; 65]> {
    let mut key = sequence(spki)?;
    let mut params = SliceReader::new(read(&mut key, Tag::Sequence)?).map_err(invalid)?;
    if params.decode::<ObjectIdentifier>().map_err(invalid)? != EC_PUBLIC_KEY
        || params.decode::<ObjectIdentifier>().map_err(invalid)? != P256
    {
        return Err(INVALID);
    }
    params.finish().map_err(invalid)?;
    let bits: BitStringRef<'_> = key.decode().map_err(invalid)?;
    key.finish().map_err(invalid)?;
    let sec1 = bits.as_bytes().ok_or(INVALID)?;
    P256PublicKey::from_bytes(sec1).map_err(invalid)?;
    sec1.try_into().map_err(invalid)
}
