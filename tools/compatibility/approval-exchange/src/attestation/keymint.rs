// SPDX-License-Identifier: MPL-2.0

use std::collections::BTreeMap;

use der::{Decode, Reader, SliceReader, Tag, Tagged, asn1::AnyRef};

use super::{Check, INVALID, invalid, read, sequence};

type List<'a> = BTreeMap<u32, AnyRef<'a>>;

pub(super) fn check(bytes: &[u8], challenge: &[u8; 32], app_digest: &[u8; 32]) -> Check<()> {
    let mut key = sequence(bytes)?;
    let version: u32 = key.decode().map_err(invalid)?;
    let level = read(&mut key, Tag::Enumerated)?;
    let key_version: u32 = key.decode().map_err(invalid)?;
    let key_level = read(&mut key, Tag::Enumerated)?;
    let supported = match version {
        3 => key_version == 4,
        4 => key_version == 41,
        100 | 200 | 300 | 400 | 500 => key_version == version,
        _ => false,
    };
    if !supported
        || !matches!(level, [1] | [2])
        || level != key_level
        || read(&mut key, Tag::OctetString)? != challenge
        || !read(&mut key, Tag::OctetString)?.is_empty()
    {
        return Err(INVALID);
    }
    let mut software = authorizations(read(&mut key, Tag::Sequence)?)?;
    let mut hardware = authorizations(read(&mut key, Tag::Sequence)?)?;
    key.finish().map_err(invalid)?;
    if software.keys().any(|tag| hardware.contains_key(tag)) {
        return Err(INVALID);
    }
    application(take(&mut software, 709, Tag::OctetString)?, app_digest)?;
    restrictions(&mut hardware)?;
    for (tag, value) in software.into_iter().chain(hardware) {
        match tag {
            303 | 305 | 503 | 509 if value.tag() == Tag::Null && value.value().is_empty() => (),
            701 | 705 | 706 | 718 | 719 => {
                value.decode_as::<u64>().map_err(invalid)?;
            }
            724 if value.tag() == Tag::OctetString && value.value().len() == 32 => (),
            _ => return Err(INVALID),
        }
    }
    Ok(())
}

fn authorizations(bytes: &[u8]) -> Check<List<'_>> {
    let mut reader = SliceReader::new(bytes).map_err(invalid)?;
    let mut list = BTreeMap::new();
    let mut last = 0;
    while !reader.is_finished() {
        let value: AnyRef<'_> = reader.decode().map_err(invalid)?;
        let tag = value.tag();
        let id = tag.number().value();
        if !tag.is_context_specific() || !tag.is_constructed() || id <= last || list.len() >= 32 {
            return Err(INVALID);
        }
        last = id;
        list.insert(id, AnyRef::from_der(value.value()).map_err(invalid)?);
    }
    Ok(list)
}

fn take<'a>(list: &mut List<'a>, id: u32, kind: Tag) -> Check<&'a [u8]> {
    let value = list.remove(&id).ok_or(INVALID)?;
    value.tag().assert_eq(kind).map_err(invalid)?;
    Ok(value.value())
}

fn restrictions(list: &mut List<'_>) -> Check<()> {
    let sign_only = u32::from_der(take(list, 1, Tag::Set)?).map_err(invalid)? == 2;
    let sha256_only = u32::from_der(take(list, 5, Tag::Set)?).map_err(invalid)? == 4;
    let ec = take(list, 2, Tag::Integer)? == [3];
    let size = take(list, 3, Tag::Integer)? == [1, 0];
    let p256 = take(list, 10, Tag::Integer)? == [1];
    let generated = take(list, 702, Tag::Integer)? == [0];
    let required = take(list, 508, Tag::Null)?.is_empty();
    if !(sign_only && sha256_only && ec && size && p256 && generated && required) {
        return Err(INVALID);
    }
    let mut boot = SliceReader::new(take(list, 704, Tag::Sequence)?).map_err(invalid)?;
    let boot_key = read(&mut boot, Tag::OctetString)?;
    let locked: bool = boot.decode().map_err(invalid)?;
    let verified = read(&mut boot, Tag::Enumerated)? == [0];
    let boot_hash = read(&mut boot, Tag::OctetString)?;
    boot.finish().map_err(invalid)?;
    if !locked || !verified || !digest_present(boot_key) || !digest_present(boot_hash) {
        return Err(INVALID);
    }
    Ok(())
}

fn digest_present(bytes: &[u8]) -> bool {
    matches!(bytes.len(), 32 | 64) && bytes.iter().any(|b| *b != 0)
}

fn application(bytes: &[u8], digest: &[u8; 32]) -> Check<()> {
    let mut app = sequence(bytes)?;
    let mut package = sequence(read(&mut app, Tag::Set)?)?;
    let name = read(&mut package, Tag::OctetString)?;
    let version: u64 = package.decode().map_err(invalid)?;
    package.finish().map_err(invalid)?;
    let mut signers = SliceReader::new(read(&mut app, Tag::Set)?).map_err(invalid)?;
    let signer = read(&mut signers, Tag::OctetString)?;
    signers.finish().map_err(invalid)?;
    app.finish().map_err(invalid)?;
    if name != b"dev.po4yka.pact.exchange" || version != 1 || signer != digest {
        return Err(INVALID);
    }
    Ok(())
}
