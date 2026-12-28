// SPDX-License-Identifier: MPL-2.0

//! The comparison spike of the signature backends (docs/CRYPTOGRAPHY.md §14.1).
//! It runs the Wycheproof vectors, the key encoding checks, the interop matrix
//! and a short timing for each backend, and prints a report. The exit code is 1
//! if a backend gives a wrong result. With the path of a log as the argument, it
//! verifies only the signatures that a phone printed to that log.

mod backend;
mod vectors;

use std::ffi::OsStr;
use std::process::ExitCode;
use std::time::Instant;

use backend::{ALL, Backend, Verdict};
use vectors::{Group, MlDsaCase, P256Case};

/// floor(n / 2) of the P-256 group order: a signature with a larger `s` is high-S.
const HALF_N: [u8; 32] = [
    0x7f, 0xff, 0xff, 0xff, 0x80, 0x00, 0x00, 0x00, 0x7f, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
    0xde, 0x73, 0x7d, 0x56, 0xd3, 0x8b, 0xcf, 0x42, 0x79, 0xdc, 0xe5, 0x61, 0x7e, 0x31, 0x92, 0xa8,
];

const MESSAGE: &[u8] = b"Pact signature backend spike";
const CONTEXTS: [&[u8]; 2] = [b"", b"Pact-Sign-1"];

fn main() -> ExitCode {
    if let Some(log) = std::env::args_os().nth(1) {
        return device(&log);
    }
    let mldsa = vectors::mldsa87();
    let p256 = vectors::p256();
    println!(
        "target: {}-{}",
        std::env::consts::ARCH,
        std::env::consts::OS
    );
    let mut failures = 0;
    for b in &ALL {
        println!("\n== {}", b.name);
        failures += check_mldsa(b, &mldsa);
        failures += wycheproof_p256(b, &p256);
        key_formats(b, &mldsa, &p256);
        timing(b, &mldsa, &p256);
    }
    failures += interop_mldsa();
    failures += interop_p256();
    println!("\nfailures: {failures}");
    if failures == 0 {
        ExitCode::SUCCESS
    } else {
        ExitCode::FAILURE
    }
}

/// Case B5 of docs/DEVICE-TEST-PLAN.md.
fn device(path: &OsStr) -> ExitCode {
    let log = match std::fs::read_to_string(path) {
        Ok(log) => log,
        Err(error) => {
            eprintln!("{}: {error}", path.display());
            return ExitCode::FAILURE;
        }
    };
    for line in log.lines().filter(|line| vectors::is_device_note(line)) {
        println!("{}", line.trim_end());
    }
    let groups = vectors::device(&log);
    let cases: usize = groups.iter().map(|g| g.cases.len()).sum();
    println!("signatures in the log: {cases}");
    let mut failures = 0;
    for b in &ALL {
        println!("\n== {}", b.name);
        failures += check_mldsa(b, &groups);
    }
    if cases > 0 && failures == 0 {
        ExitCode::SUCCESS
    } else {
        ExitCode::FAILURE
    }
}

fn check_mldsa(b: &Backend, groups: &[Group<MlDsaCase>]) -> usize {
    let (mut pass, mut unsupported, mut wrong) = (0, 0, Vec::new());
    for g in groups {
        for c in &g.cases {
            match ((b.mldsa_verify)(&g.key, &c.msg, &c.ctx, &c.sig), c.valid) {
                (Verdict::Unsupported, _) => unsupported += 1,
                (Verdict::Accept, true) | (Verdict::Reject, false) => pass += 1,
                _ => wrong.push(c.id),
            }
        }
    }
    println!("ML-DSA-87 vectors: {pass} pass, {unsupported} unsupported, wrong {wrong:?}");
    wrong.len()
}

fn wycheproof_p256(b: &Backend, groups: &[Group<P256Case>]) -> usize {
    let (mut pass, mut high_s_accepted, mut wrong) = (0, 0, Vec::new());
    for g in groups {
        for c in &g.cases {
            let verdict = (b.p256_verify)(&g.key, &c.msg, &c.sig);
            if verdict == Verdict::Accept && high_s(&c.sig) {
                high_s_accepted += 1;
            }
            match (verdict, c.valid) {
                (Verdict::Accept, true) | (Verdict::Reject, false) => pass += 1,
                _ => wrong.push(c.id),
            }
        }
    }
    println!("P-256 Wycheproof: {pass} pass, wrong {wrong:?}; high-S accepted: {high_s_accepted}");
    wrong.len()
}

fn high_s(sig: &[u8]) -> bool {
    sig.len() == 64 && sig[32..] > HALF_N[..]
}

/// Which public key encodings the backend accepts, with a valid signature.
fn key_formats(b: &Backend, mldsa: &[Group<MlDsaCase>], p256: &[Group<P256Case>]) {
    let (key, case) = first_valid(p256);
    let point = &key[1..];
    let even = key[64] % 2 == 0;
    let mut spki = vectors::hex("3059301306072a8648ce3d020106082a8648ce3d030107034200");
    spki.extend_from_slice(&key);
    let mut off_curve = key.clone();
    off_curve[64] ^= 1;
    let formats: [(&str, Vec<u8>); 5] = [
        ("uncompressed", key.clone()),
        (
            "compressed",
            [&[if even { 2 } else { 3 }], &key[1..33]].concat(),
        ),
        ("raw X||Y", point.to_vec()),
        ("SPKI DER", spki),
        ("point off the curve", off_curve),
    ];
    for (name, pk) in formats {
        println!(
            "P-256 key {name}: {:?}",
            (b.p256_verify)(&pk, &case.msg, &case.sig)
        );
    }
    let (key, case) = first_valid(mldsa);
    let mut spki = vectors::hex("30820a32300b060960864801650304031303820a2100");
    spki.extend_from_slice(&key);
    println!(
        "ML-DSA-87 key SPKI DER: {:?}",
        (b.mldsa_verify)(&spki, &case.msg, &case.ctx, &case.sig)
    );
}

fn first_valid<C: Valid>(groups: &[Group<C>]) -> (Vec<u8>, &C) {
    groups
        .iter()
        .find_map(|g| {
            g.cases
                .iter()
                .find(|c| c.valid())
                .map(|c| (g.key.clone(), c))
        })
        .expect("a valid case")
}

trait Valid {
    fn valid(&self) -> bool;
}

impl Valid for MlDsaCase {
    fn valid(&self) -> bool {
        self.valid && self.ctx.is_empty()
    }
}

impl Valid for P256Case {
    fn valid(&self) -> bool {
        self.valid
    }
}

#[expect(
    clippy::disallowed_methods,
    reason = "the spike measures the verification time on purpose"
)]
fn timing(b: &Backend, mldsa: &[Group<MlDsaCase>], p256: &[Group<P256Case>]) {
    let (key, c) = first_valid(mldsa);
    let start = Instant::now();
    for _ in 0..20 {
        assert_eq!(
            (b.mldsa_verify)(&key, &c.msg, &c.ctx, &c.sig),
            Verdict::Accept
        );
    }
    let mldsa_us = start.elapsed().as_micros() / 20;
    let (key, c) = first_valid(p256);
    let start = Instant::now();
    for _ in 0..200 {
        assert_eq!((b.p256_verify)(&key, &c.msg, &c.sig), Verdict::Accept);
    }
    let p256_us = start.elapsed().as_micros() / 200;
    println!("verify time: ML-DSA-87 {mldsa_us} us, P-256 {p256_us} us");
}

fn interop_mldsa() -> usize {
    let mut failures = 0;
    for ctx in CONTEXTS {
        println!(
            "\n== ML-DSA-87 interop, context {:?}",
            String::from_utf8_lossy(ctx)
        );
        for signer in &ALL {
            let Some(s) = (signer.mldsa_sign)(MESSAGE, ctx) else {
                println!("{} signs: unsupported", signer.name);
                continue;
            };
            let hedged = s.first != s.second;
            let mut verdicts = Vec::new();
            for verifier in &ALL {
                let v = (verifier.mldsa_verify)(&s.public_key, MESSAGE, ctx, &s.first);
                let second = (verifier.mldsa_verify)(&s.public_key, MESSAGE, ctx, &s.second);
                let changed =
                    (verifier.mldsa_verify)(&s.public_key, b"another message", ctx, &s.first);
                if v == Verdict::Reject || second == Verdict::Reject || changed == Verdict::Accept {
                    failures += 1;
                }
                verdicts.push(format!("{} {v:?}", verifier.name));
            }
            println!(
                "{} signs (two signatures differ: {hedged}): {}",
                signer.name,
                verdicts.join(", ")
            );
        }
    }
    failures
}

fn interop_p256() -> usize {
    println!("\n== P-256 interop, 16 signatures each");
    let mut failures = 0;
    for signer in &ALL {
        let s = (signer.p256_sign)(MESSAGE, 16);
        let high = s.signatures.iter().filter(|sig| high_s(sig)).count();
        let mut verdicts = Vec::new();
        for verifier in &ALL {
            let accepted = s
                .signatures
                .iter()
                .filter(|sig| {
                    (verifier.p256_verify)(&s.public_key, MESSAGE, sig) == Verdict::Accept
                })
                .count();
            failures += 16 - accepted;
            verdicts.push(format!("{} {accepted}/16", verifier.name));
        }
        println!(
            "{} signs ({high} high-S): {}",
            signer.name,
            verdicts.join(", ")
        );
    }
    failures
}
