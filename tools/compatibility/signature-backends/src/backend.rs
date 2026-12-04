// SPDX-License-Identifier: MPL-2.0

//! One adapter for each candidate backend. Each adapter calls the public API of
//! its crate and adds no check beyond what the API types require, so the report
//! shows what the crate accepts.

/// The result of a verification.
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Verdict {
    Accept,
    Reject,
    /// The backend has no API for the input, for example a non-empty context.
    Unsupported,
}

impl Verdict {
    fn of(accepted: bool) -> Self {
        if accepted { Self::Accept } else { Self::Reject }
    }
}

/// A fresh ML-DSA-87 key and two signatures of one message.
pub struct MlDsaSignatures {
    pub public_key: Vec<u8>,
    pub first: Vec<u8>,
    pub second: Vec<u8>,
}

/// A fresh P-256 key (uncompressed point) and signatures of one message.
pub struct P256Signatures {
    pub public_key: Vec<u8>,
    pub signatures: Vec<Vec<u8>>,
}

/// (public key, message, context, signature)
type MlDsaVerify = fn(&[u8], &[u8], &[u8], &[u8]) -> Verdict;

pub struct Backend {
    pub name: &'static str,
    pub mldsa_verify: MlDsaVerify,
    /// (message, context). `None` when the backend cannot sign with the context.
    pub mldsa_sign: fn(&[u8], &[u8]) -> Option<MlDsaSignatures>,
    /// (public key, message, r || s)
    pub p256_verify: fn(&[u8], &[u8], &[u8]) -> Verdict,
    /// (message, count)
    pub p256_sign: fn(&[u8], usize) -> P256Signatures,
}

pub const ALL: [Backend; 3] = [
    Backend {
        name: "RustCrypto",
        mldsa_verify: rustcrypto::mldsa_verify,
        mldsa_sign: rustcrypto::mldsa_sign,
        p256_verify: rustcrypto::p256_verify,
        p256_sign: rustcrypto::p256_sign,
    },
    Backend {
        name: "libcrux",
        mldsa_verify: libcrux::mldsa_verify,
        mldsa_sign: libcrux::mldsa_sign,
        p256_verify: libcrux::p256_verify,
        p256_sign: libcrux::p256_sign,
    },
    Backend {
        name: "aws-lc-rs",
        mldsa_verify: awslc::mldsa_verify,
        mldsa_sign: awslc::mldsa_sign,
        p256_verify: awslc::p256_verify,
        p256_sign: awslc::p256_sign,
    },
];

/// 32 bytes from the system CSPRNG, through AWS-LC, for the key seeds and the
/// signing randomness of all backends.
fn random32() -> [u8; 32] {
    let mut bytes = [0u8; 32];
    aws_lc_rs::rand::fill(&mut bytes).expect("system randomness");
    bytes
}

mod rustcrypto {
    use super::{MlDsaSignatures, P256Signatures, Verdict, random32};
    use ml_dsa::common::getrandom::SysRng;
    use ml_dsa::{
        EncodedSignature, EncodedVerifyingKey, MlDsa87, Signature, SigningKey, VerifyingKey,
    };
    use p256::ecdsa::signature::{RandomizedSigner, Verifier};

    pub fn mldsa_verify(pk: &[u8], msg: &[u8], ctx: &[u8], sig: &[u8]) -> Verdict {
        let Ok(pk) = EncodedVerifyingKey::<MlDsa87>::try_from(pk) else {
            return Verdict::Reject;
        };
        let Ok(sig) = EncodedSignature::<MlDsa87>::try_from(sig) else {
            return Verdict::Reject;
        };
        let Some(sig) = Signature::<MlDsa87>::decode(&sig) else {
            return Verdict::Reject;
        };
        Verdict::of(VerifyingKey::<MlDsa87>::decode(&pk).verify_with_context(msg, ctx, &sig))
    }

    pub fn mldsa_sign(msg: &[u8], ctx: &[u8]) -> Option<MlDsaSignatures> {
        let key = SigningKey::<MlDsa87>::from_seed(&random32().into());
        let sign = || {
            key.expanded_key()
                .sign_randomized(msg, ctx, &mut SysRng)
                .expect("ML-DSA signature")
                .encode()
                .to_vec()
        };
        Some(MlDsaSignatures {
            public_key: key.expanded_key().verifying_key().encode().to_vec(),
            first: sign(),
            second: sign(),
        })
    }

    pub fn p256_verify(pk: &[u8], msg: &[u8], sig: &[u8]) -> Verdict {
        let Ok(pk) = p256::ecdsa::VerifyingKey::from_sec1_bytes(pk) else {
            return Verdict::Reject;
        };
        let Ok(sig) = p256::ecdsa::Signature::from_slice(sig) else {
            return Verdict::Reject;
        };
        Verdict::of(pk.verify(msg, &sig).is_ok())
    }

    pub fn p256_sign(msg: &[u8], count: usize) -> P256Signatures {
        let key = loop {
            if let Ok(key) = p256::ecdsa::SigningKey::from_slice(&random32()) {
                break key;
            }
        };
        let signatures = (0..count)
            .map(|_| {
                let sig: p256::ecdsa::Signature = key
                    .try_sign_with_rng(&mut SysRng, msg)
                    .expect("P-256 signature");
                sig.to_bytes().to_vec()
            })
            .collect();
        P256Signatures {
            public_key: key.verifying_key().to_sec1_bytes().to_vec(),
            signatures,
        }
    }
}

mod libcrux {
    use super::{MlDsaSignatures, P256Signatures, Verdict, random32};
    use libcrux_ecdsa::DigestAlgorithm;
    use libcrux_ecdsa::p256::{PrivateKey, PublicKey, Signature};
    use libcrux_ml_dsa::ml_dsa_87::{self, MLDSA87Signature, MLDSA87VerificationKey};
    use ml_dsa::common::getrandom::SysRng;

    pub fn mldsa_verify(pk: &[u8], msg: &[u8], ctx: &[u8], sig: &[u8]) -> Verdict {
        let Ok(pk) = <[u8; 2592]>::try_from(pk) else {
            return Verdict::Reject;
        };
        let Ok(sig) = <[u8; 4627]>::try_from(sig) else {
            return Verdict::Reject;
        };
        let result = ml_dsa_87::verify(
            &MLDSA87VerificationKey::new(pk),
            msg,
            ctx,
            &MLDSA87Signature::new(sig),
        );
        Verdict::of(result.is_ok())
    }

    pub fn mldsa_sign(msg: &[u8], ctx: &[u8]) -> Option<MlDsaSignatures> {
        let pair = ml_dsa_87::generate_key_pair(random32());
        let sign = || {
            ml_dsa_87::sign(&pair.signing_key, msg, ctx, random32())
                .expect("ML-DSA signature")
                .as_slice()
                .to_vec()
        };
        Some(MlDsaSignatures {
            public_key: pair.verification_key.as_slice().to_vec(),
            first: sign(),
            second: sign(),
        })
    }

    pub fn p256_verify(pk: &[u8], msg: &[u8], sig: &[u8]) -> Verdict {
        let Ok(pk) = PublicKey::try_from(pk) else {
            return Verdict::Reject;
        };
        let Ok(sig) = <[u8; 64]>::try_from(sig) else {
            return Verdict::Reject;
        };
        let sig = Signature::from_bytes(sig);
        Verdict::of(libcrux_ecdsa::p256::verify(DigestAlgorithm::Sha256, msg, &sig, &pk).is_ok())
    }

    pub fn p256_sign(msg: &[u8], count: usize) -> P256Signatures {
        let key = loop {
            if let Ok(key) = PrivateKey::try_from(&random32()) {
                break key;
            }
        };
        let mut public_key = vec![0x04];
        public_key.extend_from_slice(key.public_key().expect("public key").as_ref() as &[u8]);
        let signatures = (0..count)
            .map(|_| {
                let sig = libcrux_ecdsa::p256::rand::sign(
                    DigestAlgorithm::Sha256,
                    msg,
                    &key,
                    &mut SysRng,
                )
                .expect("P-256 signature");
                let (r, s) = sig.as_bytes();
                [r.as_slice(), s.as_slice()].concat()
            })
            .collect();
        P256Signatures {
            public_key,
            signatures,
        }
    }
}

mod awslc {
    use super::{MlDsaSignatures, P256Signatures, Verdict};
    use aws_lc_rs::rand::SystemRandom;
    use aws_lc_rs::signature::{
        ECDSA_P256_SHA256_FIXED, ECDSA_P256_SHA256_FIXED_SIGNING, EcdsaKeyPair, KeyPair, ML_DSA_87,
        ML_DSA_87_SIGNING, PqdsaKeyPair, UnparsedPublicKey,
    };

    pub fn mldsa_verify(pk: &[u8], msg: &[u8], ctx: &[u8], sig: &[u8]) -> Verdict {
        if !ctx.is_empty() {
            return Verdict::Unsupported;
        }
        Verdict::of(
            UnparsedPublicKey::new(&ML_DSA_87, pk)
                .verify(msg, sig)
                .is_ok(),
        )
    }

    pub fn mldsa_sign(msg: &[u8], ctx: &[u8]) -> Option<MlDsaSignatures> {
        if !ctx.is_empty() {
            return None;
        }
        let pair = PqdsaKeyPair::generate(&ML_DSA_87_SIGNING).expect("ML-DSA key");
        let sign = || {
            let mut sig = vec![0u8; 4627];
            let len = pair.sign(msg, &mut sig).expect("ML-DSA signature");
            sig.truncate(len);
            sig
        };
        Some(MlDsaSignatures {
            public_key: pair.public_key().as_ref().to_vec(),
            first: sign(),
            second: sign(),
        })
    }

    pub fn p256_verify(pk: &[u8], msg: &[u8], sig: &[u8]) -> Verdict {
        Verdict::of(
            UnparsedPublicKey::new(&ECDSA_P256_SHA256_FIXED, pk)
                .verify(msg, sig)
                .is_ok(),
        )
    }

    pub fn p256_sign(msg: &[u8], count: usize) -> P256Signatures {
        let rng = SystemRandom::new();
        let pair = EcdsaKeyPair::generate(&ECDSA_P256_SHA256_FIXED_SIGNING).expect("P-256 key");
        let signatures = (0..count)
            .map(|_| {
                pair.sign(&rng, msg)
                    .expect("P-256 signature")
                    .as_ref()
                    .to_vec()
            })
            .collect();
        P256Signatures {
            public_key: pair.public_key().as_ref().to_vec(),
            signatures,
        }
    }
}
