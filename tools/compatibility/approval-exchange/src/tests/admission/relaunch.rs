// SPDX-License-Identifier: MPL-2.0

//! Start a separate test process with the committed SQLite database. Only the
//! simulated OS key store survives outside the application. Its test items
//! reach the child through an anonymous pipe and are never written to disk.

use super::*;
use pact_crypto::{
    provider::PlatformSecureStorage,
    secret::SecretBytes,
    secure_storage::{
        AccessPolicy::{UnlockedDevice, UserPresence},
        SecretItem::{self, *},
    },
};
use std::{
    io::{Read, Write},
    path::Path,
    process::{Command, Stdio},
};
use zeroize::Zeroizing;

pub(super) const MARKER: &str = ".pact-admission-relaunch-test";
const ITEMS: [SecretItem; 6] = [
    VaultDekA,
    VaultDekB,
    RecipientSeedA,
    RecipientSeedB,
    VaultAnchorA,
    VaultAnchorB,
];

pub(super) fn check(d: &Device, expected: &[u8]) {
    d.session.lock();
    std::fs::write(d.path.join(MARKER), []).unwrap();
    let mut child = Command::new(std::env::current_exe().unwrap())
        .args([
            "--exact",
            "tests::admission::admission_restores_the_exact_introduction_and_completes_directly",
        ])
        .current_dir(&d.path)
        .stdin(Stdio::piped())
        .spawn()
        .unwrap();
    let mut pipe = child.stdin.take().unwrap();
    for item in ITEMS {
        let policy = if item.accepts(UserPresence) {
            UserPresence
        } else {
            UnlockedDevice
        };
        let value = d.slots.open(item, policy).unwrap();
        pipe.write_all(&[u8::from(value.is_some())]).unwrap();
        if let Some(value) = value {
            pipe.write_all(value.expose_secret()).unwrap();
        }
    }
    drop(pipe);
    assert!(child.wait().unwrap().success());
    let restored = std::fs::read(d.path.join("exported-introduction")).unwrap();
    assert_eq!(restored, expected);
}

pub(super) fn resume_in_child(path: &Path) {
    let hardware = device(1);
    let mut pipe = std::io::stdin().lock();
    for item in ITEMS {
        let mut present = [0; 1];
        pipe.read_exact(&mut present).unwrap();
        if present == [1] {
            let policy = if item.accepts(UserPresence) {
                UserPresence
            } else {
                UnlockedDevice
            };
            let mut bytes = Zeroizing::new(vec![0; item.value_len()]);
            pipe.read_exact(&mut bytes).unwrap();
            let secret = SecretBytes::from_vec(std::mem::take(&mut *bytes)).unwrap();
            hardware.slots.protect(item, policy, &secret).unwrap();
        }
    }
    let session = reopen(&hardware, path, 1);
    session.admission_resume().unwrap();
    let saved = session.admission_packet().unwrap();
    session.admission_handoff(saved.clone()).unwrap();
    std::fs::write(path.join("exported-introduction"), saved).unwrap();
    session.lock();
}
