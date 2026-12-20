// SPDX-License-Identifier: MPL-2.0

use super::*;

impl Snapshot {
    pub(crate) fn record_id(&self, kind: u64) -> Result<Id> {
        self.records
            .iter()
            .chain(&self.pages)
            .find(|record| record.kind == kind)
            .map(|record| record.id)
            .ok_or(INVALID)
    }
}

const RECORD: [u8; 17] = [
    185, 119, 36, 237, 188, 108, 163, 56, 150, 5, 79, 80, 88, 47, 224, 77, 170,
];
const MANIFEST: [u8; 17] = [
    99, 212, 229, 97, 118, 173, 222, 90, 98, 20, 183, 228, 19, 118, 201, 146, 240,
];

/// Public inputs of `tools/compatibility/storage_probe.py`: vault 8, salt 9,
/// DEK 10, generation 1, nonce 0..24, value C([]).
fn fixture() -> Result<(SecretBytes, Bootstrap, Record)> {
    let mut nonce = [0; 24];
    for (i, b) in (0u8..24).zip(&mut nonce) {
        *b = i;
    }
    let boot = Bootstrap {
        vault: [8; 32],
        salt: [9; 32],
        generation: 1,
        version: 1,
        nonce,
        manifest: Vec::new(),
    };
    let rec = Record {
        id: [11; 32],
        kind: 2,
        version: 1,
        value: Zeroizing::new(vec![0x80]),
    };
    Ok((SecretBytes::from_vec(vec![10; 32])?, boot, rec))
}

fn open_record(dek: &SecretBytes, boot: &Bootstrap, rec: &Record, sealed: &[u8]) -> Result<()> {
    let mut header = Writer::default();
    rec.header(boot, &boot.nonce, &mut header)?;
    let value = open(
        dek,
        &boot.salt,
        &rec.context(&boot.vault)?,
        &boot.nonce,
        &header.finish(),
        sealed,
    )?;
    assert_eq!(*value, [0x80]);
    Ok(())
}

fn open_manifest(dek: &SecretBytes, boot: &Bootstrap, sealed: &[u8]) -> Result<()> {
    let value = open(
        dek,
        &boot.salt,
        &boot.context()?,
        &boot.nonce,
        &boot.header(&boot.nonce)?,
        sealed,
    )?;
    assert_eq!(*value, [0x80]);
    Ok(())
}

/// A different vault ID, salt or nonce. A record and the manifest both use them.
const BOOTSTRAP_CHANGES: [fn(&mut Bootstrap); 3] = [
    |b| b.vault = [7; 32],
    |b| b.salt = [7; 32],
    |b| b.nonce = [0; 24],
];

fn flip_tag(sealed: &[u8]) -> Vec<u8> {
    let mut changed = sealed.to_vec();
    if let Some(last) = changed.last_mut() {
        *last ^= 1;
    }
    changed
}

/// Positive record vector: `storage_probe.py` and libsodium 1.0.22 seal these
/// bytes for record ID 11 and type 2. `seal` draws its own nonce, so Rust opens
/// the probe bytes with the fixture nonce; `pact-crypto` checks the seal side.
#[test]
fn rust_opens_the_record_of_the_independent_host_probe() -> Result<()> {
    let (dek, boot, rec) = fixture()?;
    open_record(&dek, &boot, &rec, &RECORD)
}

/// Negative record vectors: a changed or short ciphertext, a wrong DEK, and
/// lookup under a different record ID, type, version, vault, salt or nonce,
/// fail authentication.
#[test]
fn a_changed_record_vector_fails_authentication() -> Result<()> {
    let (dek, boot, rec) = fixture()?;
    let fail = Err(ErrorCategory::InvalidEvidence);
    for sealed in [&flip_tag(&RECORD)[..], &RECORD[..15], &[]] {
        assert_eq!(open_record(&dek, &boot, &rec, sealed), fail);
    }
    let wrong = SecretBytes::from_vec(vec![7; 32])?;
    assert_eq!(open_record(&wrong, &boot, &rec, &RECORD), fail);
    let records: [fn(&mut Record); 3] = [|r| r.id = [12; 32], |r| r.kind = 3, |r| r.version = 2];
    for change in records {
        let mut changed = fixture()?.2;
        change(&mut changed);
        assert_eq!(open_record(&dek, &boot, &changed, &RECORD), fail);
    }
    for change in BOOTSTRAP_CHANGES {
        let mut changed = fixture()?.1;
        change(&mut changed);
        assert_eq!(open_record(&dek, &changed, &rec, &RECORD), fail);
    }
    Ok(())
}

/// Positive manifest vector: `storage_probe.py` and libsodium 1.0.22 seal
/// these bytes for manifest version 1 and generation 1.
#[test]
fn rust_opens_the_manifest_of_the_independent_host_probe() -> Result<()> {
    let (dek, boot, _) = fixture()?;
    open_manifest(&dek, &boot, &MANIFEST)
}

/// Negative manifest vectors: a changed or short ciphertext, a wrong DEK,
/// and a different manifest version, generation, vault, salt or nonce, fail
/// authentication.
#[test]
fn a_changed_manifest_vector_fails_authentication() -> Result<()> {
    let (dek, boot, _) = fixture()?;
    let fail = Err(ErrorCategory::InvalidEvidence);
    for sealed in [&flip_tag(&MANIFEST)[..], &MANIFEST[..15], &[]] {
        assert_eq!(open_manifest(&dek, &boot, sealed), fail);
    }
    let wrong = SecretBytes::from_vec(vec![7; 32])?;
    assert_eq!(open_manifest(&wrong, &boot, &MANIFEST), fail);
    let versions: [fn(&mut Bootstrap); 2] = [|b| b.version = 2, |b| b.generation = 2];
    for change in versions.into_iter().chain(BOOTSTRAP_CHANGES) {
        let mut changed = fixture()?.1;
        change(&mut changed);
        assert_eq!(open_manifest(&dek, &changed, &MANIFEST), fail);
    }
    Ok(())
}

#[expect(
    clippy::disallowed_methods,
    reason = "The recovery test child must exit after a row write and before SQLite commit."
)]
pub(super) fn interrupt_after_row_write() {
    if std::env::var("PACT_TEST_VAULT_FAULT").as_deref() == Ok("mid-transaction") {
        std::process::exit(74);
    }
}
