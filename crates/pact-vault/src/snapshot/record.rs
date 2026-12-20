// SPDX-License-Identifier: MPL-2.0

use super::{Bootstrap, INVALID, Id, Result};
use pact_codec::{Reader, Writer};
use pact_crypto::secret::SecretBytes;
use pact_crypto::vault::{digest, open};
use zeroize::Zeroizing;

pub(super) struct Record {
    pub(super) id: Id,
    pub(super) kind: u64,
    pub(super) version: u64,
    pub(super) value: Zeroizing<Vec<u8>>,
}

impl Record {
    pub(super) fn open(
        r: &mut Reader<'_>,
        boot: &Bootstrap,
        dek: &SecretBytes,
        db: &rusqlite::Connection,
    ) -> Result<Self> {
        r.array(2)?;
        let (mut rec, nonce) = Self::read_header(r, boot)?;
        let expected = r.fixed::<64>()?;
        let mut statement = db
            .prepare("SELECT id,sealed FROM records WHERE id=?1")
            .map_err(|_| super::STORAGE)?;
        let mut rows = statement.query([rec.id]).map_err(|_| super::STORAGE)?;
        let row = rows.next().map_err(|_| super::STORAGE)?.ok_or(INVALID)?;
        let id = row
            .get_ref(0)
            .map_err(|_| INVALID)?
            .as_blob()
            .map_err(|_| INVALID)?;
        let sealed = row
            .get_ref(1)
            .map_err(|_| INVALID)?
            .as_blob()
            .map_err(|_| INVALID)?;
        let limit = 4096;
        #[cfg(feature = "test-exchange")]
        let limit = if rec.kind == 3 {
            crate::ADMISSION_LIMIT + 256
        } else {
            limit
        };
        if rec.id != id || !(16..=limit).contains(&sealed.len()) || digest(sealed) != expected {
            return Err(INVALID);
        }
        let mut h = Writer::default();
        rec.header(boot, &nonce, &mut h)?;
        rec.value = open(
            dek,
            &boot.salt,
            &rec.context(&boot.vault)?,
            &nonce,
            &h.finish(),
            sealed,
        )?;
        Ok(rec)
    }

    pub(super) fn context(&self, vault: &Id) -> Result<Vec<u8>> {
        let mut w = Writer::default();
        w.array(4)?;
        w.text("Pact/VaultRecord/1")?;
        w.bytes(vault)?;
        w.uint(self.kind)?;
        w.bytes(&self.id)?;
        Ok(w.finish())
    }
    pub(super) fn header(&self, boot: &Bootstrap, nonce: &[u8; 24], w: &mut Writer) -> Result<()> {
        w.map(7)?;
        w.uint(0)?;
        w.uint(1)?;
        w.uint(1)?;
        w.bytes(&boot.vault)?;
        w.uint(2)?;
        w.bytes(&self.id)?;
        w.uint(3)?;
        w.uint(self.kind)?;
        w.uint(4)?;
        w.uint(self.version)?;
        w.uint(5)?;
        w.uint(boot.generation)?;
        w.uint(6)?;
        w.bytes(nonce)
    }
    fn read_header(r: &mut Reader<'_>, boot: &Bootstrap) -> Result<(Self, [u8; 24])> {
        r.map(7)?;
        r.require(0)?;
        r.require(1)?;
        r.require(1)?;
        if r.fixed::<32>()? != boot.vault {
            return Err(INVALID);
        }
        r.require(2)?;
        let id = r.fixed()?;
        r.require(3)?;
        let kind = r.uint()?;
        r.require(4)?;
        let version = r.uint()?;
        if !(1..=super::pages::LAST_KIND).contains(&kind) || version == 0 {
            return Err(INVALID);
        }
        r.require(5)?;
        r.require(boot.generation)?;
        r.require(6)?;
        let nonce = r.fixed()?;
        Ok((
            Self {
                id,
                kind,
                version,
                value: Zeroizing::default(),
            },
            nonce,
        ))
    }
}
