// SPDX-License-Identifier: MPL-2.0

//! Schemas, deterministic CBOR, and limits (`docs/ARCHITECTURE.md` §4.4).
//!
//! This crate will own the message schemas with their field registry and the
//! strict decoder of `docs/CRYPTOGRAPHY.md` §5. The decoder enforces the depth,
//! count, and size limits before it allocates, and it rejects each encoding
//! that is not the single deterministic encoding of the value.
//!
//! The crate has no code yet. The CBOR library, or the decision to write the
//! decoder in this crate, is not selected (`docs/CRYPTOGRAPHY.md` §5.1).

#![forbid(unsafe_code)]
