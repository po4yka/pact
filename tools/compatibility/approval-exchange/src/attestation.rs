// SPDX-License-Identifier: MPL-2.0

//! Approval Exchange checks a Google Android attestation on the contact device.
//! The challenge and APK signer digest must come from independent local pins.
//! Only the contact's HTTPS client can supply the Google status list and its age.

use std::{fmt::Write, time::Duration};

use der::{Decode, Reader, SliceReader, Tag, Tagged, asn1::AnyRef};
use pact_types::ErrorCategory;
use ring::digest::{SHA256, digest};
use rustls_pki_types::{CertificateDer, UnixTime};
use webpki::{EndEntityCert, KeyUsage};

mod certificate;
mod keymint;
mod revocation;

type Check<T> = Result<T, ErrorCategory>;
const INVALID: ErrorCategory = ErrorCategory::InvalidEvidence;

/// SHA-256 of each DER certificate at https://android.googleapis.com/attestation/root.
const ROOTS: [&str; 2] = [
    "cedb1cb6dc896ae5ec797348bce9286753c2b38ee71ce0fbe34a9a1248800dfc",
    "6d9db4ce6c5c0b293166d08986e05774a8776ceb525d9e4329520de12ba4bcc0",
];

pub(crate) struct Status<'a> {
    pub bytes: &'a [u8],
    pub fetched: u64,
    pub max_age: u64,
}

pub(crate) struct Registration {
    pub key: [u8; 65],
    pub expires: u64,
}

/// Verifies the complete chain in leaf-first order and returns the registered SEC1 key.
/// The caller must associate the key with the pinned responder device and epoch.
pub(crate) fn verify(
    chain: &[Vec<u8>],
    challenge: &[u8; 32],
    app_digest: &[u8; 32],
    status: Status<'_>,
    now: u64,
) -> Check<Registration> {
    if !(2..=8).contains(&chain.len())
        || chain.iter().any(|c| c.is_empty() || c.len() > 8192)
        || *challenge == [0; 32]
        || *app_digest == [0; 32]
    {
        return Err(INVALID);
    }
    let expires = revocation::check_age(status.fetched, status.max_age, now)?;
    let anchor = chain.last().ok_or(INVALID)?;
    if !ROOTS.contains(&hex(digest(&SHA256, anchor).as_ref())?.as_str()) {
        return Err(INVALID);
    }
    let (mut registration, serials) = check_chain(chain, challenge, app_digest, now)?;
    revocation::check(status.bytes, &serials)?;
    registration.expires = registration.expires.min(expires);
    Ok(registration)
}

fn check_chain<'a>(
    chain: &'a [Vec<u8>],
    challenge: &[u8; 32],
    app_digest: &[u8; 32],
    now: u64,
) -> Check<(Registration, Vec<&'a [u8]>)> {
    let certificates = chain
        .iter()
        .map(|cert| CertificateDer::from(cert.as_slice()))
        .collect::<Vec<_>>();
    let [first, intermediates @ .., root] = certificates.as_slice() else {
        return Err(INVALID);
    };
    let anchors = [webpki::anchor_from_trusted_cert(root).map_err(invalid)?];
    let leaf = EndEntityCert::try_from(first).map_err(invalid)?;
    let verified = leaf
        .verify_for_usage(
            webpki::ALL_VERIFICATION_ALGS,
            &anchors,
            intermediates,
            UnixTime::since_unix_epoch(Duration::from_secs(now)),
            KeyUsage::client_auth(),
            None,
            None,
        )
        .map_err(invalid)?;
    if !verified
        .intermediate_certificates()
        .map(|c| c.der())
        .eq(intermediates.iter().cloned())
    {
        return Err(INVALID);
    }
    let mut expires = u64::MAX;
    let mut serials = Vec::with_capacity(chain.len());
    for (i, cert) in chain.iter().enumerate() {
        let fields = certificate::fields(cert, now, i == 0)?;
        expires = expires.min(fields.expires);
        serials.push(fields.serial);
        if fields.provisioning && i != 1 {
            return Err(INVALID);
        }
        if i == 0 {
            keymint::check(fields.attestation.ok_or(INVALID)?, challenge, app_digest)?;
        } else if fields.attestation.is_some() {
            return Err(INVALID);
        }
    }
    let key = certificate::confirmation_key(leaf.subject_public_key_info().as_ref())?;
    Ok((Registration { key, expires }, serials))
}

fn invalid<T>(_: T) -> ErrorCategory {
    INVALID
}

fn sequence(bytes: &[u8]) -> Check<SliceReader<'_>> {
    let value = AnyRef::from_der(bytes).map_err(invalid)?;
    value.tag().assert_eq(Tag::Sequence).map_err(invalid)?;
    SliceReader::new(value.value()).map_err(invalid)
}

fn read<'a>(reader: &mut SliceReader<'a>, tag: Tag) -> Check<&'a [u8]> {
    let value: AnyRef<'a> = reader.decode().map_err(invalid)?;
    value.tag().assert_eq(tag).map_err(invalid)?;
    Ok(value.value())
}

fn hex(bytes: &[u8]) -> Check<String> {
    let mut hex = String::new();
    for byte in bytes {
        write!(hex, "{byte:02x}").map_err(invalid)?;
    }
    Ok(hex)
}

#[cfg(test)]
mod tests;
