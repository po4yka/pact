// SPDX-License-Identifier: MPL-2.0

#![no_main]

use libfuzzer_sys::fuzz_target;
use pact_codec::{Reader, Writer, initial_seed_commitment};

fuzz_target!(|data: &[u8]| {
    if let Ok(capsule) = pact_codec::Capsule::read(data) {
        assert_eq!(capsule.enc.len(), 1120);
        assert!(capsule.ciphertext.len() >= 16);
    }
    if data.len() > 512 {
        return;
    }
    if let Ok(digest) = initial_seed_commitment(data) {
        let mut writer = Writer::default();
        writer.array(3).unwrap();
        writer.uint(1).unwrap();
        writer.uint(1).unwrap();
        writer.bytes(&digest).unwrap();
        assert_eq!(writer.finish(), data);
    }
    let mut r = Reader::new(data);
    let mut w = Writer::default();
    let result = (|| {
        r.map(2)?;
        w.map(2)?;
        r.require(0)?;
        w.uint(0)?;
        let value = r.uint()?;
        w.uint(value)?;
        r.require(1)?;
        w.uint(1)?;
        r.array(2)?;
        w.array(2)?;
        w.bytes(&r.fixed::<32>()?)?;
        w.text(r.text(128)?)?;
        r.finish()
    })();
    if result.is_ok() {
        assert_eq!(w.finish(), data);
    }
});
