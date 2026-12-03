// SPDX-License-Identifier: MPL-2.0

use super::*;

/// Public fixture from `tools/compatibility/storage_probe.py` (`destination_record`)
/// and libsodium 1.0.22: generation 1, type 2, value C([]).
#[test]
fn rust_seals_the_same_record_as_the_independent_host_probe() -> Result<()> {
    let dek = SecretBytes::from_vec(vec![10; 32])?;
    let boot = Bootstrap {
        vault: [8; 32],
        salt: [9; 32],
        generation: 1,
        version: 1,
        nonce: [0; 24],
        manifest: Vec::new(),
    };
    let rec = Record {
        id: [11; 32],
        kind: 2,
        version: 1,
        value: Zeroizing::new(vec![0x80]),
    };
    let mut nonce = [0; 24];
    for (i, b) in (0u8..24).zip(&mut nonce) {
        *b = i;
    }
    let mut header = Writer::default();
    rec.header(&boot, &nonce, &mut header)?;
    let sealed = seal(
        &dek,
        &boot.salt,
        &rec.context(&boot.vault)?,
        &nonce,
        &header.finish(),
        &rec.value,
    )?;
    assert_eq!(
        sealed,
        [
            185, 119, 36, 237, 188, 108, 163, 56, 150, 5, 79, 80, 88, 47, 224, 77, 170
        ]
    );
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
