// SPDX-License-Identifier: MPL-2.0

//! Canonical key-mode 1. Password mode has no device acceptance yet.

use crate::{TrialError::Rejected, error::Result};
use pact_codec::{Reader, Writer};
use pact_crypto::{portable, secret::SecretBytes};
use pact_types::ErrorCategory;
use zeroize::Zeroizing;

const LIMIT: usize = 16 * 1024 * 1024;
const HEADER_LEN: usize = 36;

fn header(nonce: &[u8; 24]) -> std::result::Result<Vec<u8>, ErrorCategory> {
    let mut w = Writer::default();
    w.map(5)?;
    for n in [0, 1, 1, 1, 2, 1, 3] {
        w.uint(n)?;
    }
    w.bytes(nonce)?;
    w.uint(4)?;
    w.map(0)?;
    Ok(w.finish())
}

pub(crate) fn seal(key: &SecretBytes, data: &[u8]) -> Result<Vec<u8>> {
    let (nonce, sealed) = portable::seal(key, header, data)?;
    let mut payload = Writer::default();
    payload.uint(1)?;
    payload.bytes(&sealed)?;
    let file = [&[0xa2, 0][..], &header(&nonce)?, &payload.finish()].concat();
    if file.len() > LIMIT {
        return Err(Rejected);
    }
    Ok(file)
}

pub(super) struct Envelope<'a> {
    nonce: [u8; 24],
    data: &'a [u8],
}

impl<'a> Envelope<'a> {
    pub(super) fn read(file: &'a [u8]) -> Result<Self> {
        if file.len() > LIMIT {
            return Err(Rejected);
        }
        let mut r = Reader::new(file);
        r.map(2)?;
        r.require(0)?;
        r.map(5)?;
        for n in [0, 1, 1, 1, 2, 1, 3] {
            r.require(n)?;
        }
        let nonce = r.fixed()?;
        r.require(4)?;
        r.map(0)?;
        r.require(1)?;
        let data = r.bytes(LIMIT)?;
        r.finish()?;
        if data.len() <= 16 || file.get(2..2 + HEADER_LEN) != Some(header(&nonce)?.as_slice()) {
            return Err(Rejected);
        }
        Ok(Self { nonce, data })
    }

    pub(super) fn open(&self, key: &SecretBytes) -> Result<Zeroizing<Vec<u8>>> {
        Ok(portable::open(
            key,
            &self.nonce,
            &header(&self.nonce)?,
            self.data,
        )?)
    }
}
