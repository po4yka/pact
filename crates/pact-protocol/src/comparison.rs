// SPDX-License-Identifier: MPL-2.0

//! The comparison codes of a pairing in person (`docs/DESIGN.md` §5.4).
//!
//! Both users compare two full codes: the code of the offer (comparison 1
//! of 2) and the code of the introduction (comparison 2 of 2). Each code is
//! the full 64-byte digest of its transcript. Rust gives it as numbered
//! groups of eight lowercase hexadecimal digits, so both platforms show the
//! same groups in the same order. A short part of a code is not a safe
//! comparison (`docs/ARCHITECTURE.md` §6.3), so the model has only full
//! codes.
//!
//! The digests come from the pairing transcript. The transcript is a
//! candidate until the protocol freeze (`docs/ARCHITECTURE.md` §6.2).

use core::fmt::Write as _;

/// The step of a comparison.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum ComparisonStep {
    /// The code of the offer: comparison 1 of 2.
    Offer,
    /// The code of the introduction: comparison 2 of 2.
    Introduction,
}

impl ComparisonStep {
    /// The number of comparisons of a pairing.
    pub const TOTAL: u8 = 2;

    /// Returns the position of the step: 1 or 2.
    #[must_use]
    pub const fn position(self) -> u8 {
        match self {
            Self::Offer => 1,
            Self::Introduction => 2,
        }
    }
}

/// A full comparison code as numbered groups.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct ComparisonCode {
    step: ComparisonStep,
    groups: Vec<String>,
}

impl ComparisonCode {
    /// The number of digest bytes in one group.
    pub const GROUP_BYTES: usize = 4;
    /// The number of groups of a code.
    pub const GROUPS: usize = 16;

    /// Makes the code of a 64-byte transcript digest.
    #[must_use]
    pub fn new(step: ComparisonStep, digest: &[u8; 64]) -> Self {
        let groups = digest
            .as_chunks::<{ Self::GROUP_BYTES }>()
            .0
            .iter()
            .map(|group| {
                group.iter().fold(String::new(), |mut text, byte| {
                    let _ = write!(text, "{byte:02x}");
                    text
                })
            })
            .collect();
        Self { step, groups }
    }

    /// Returns the step of the code.
    #[must_use]
    pub const fn step(&self) -> ComparisonStep {
        self.step
    }

    /// Returns the groups in their order. The first group has the number 1.
    #[must_use]
    pub fn groups(&self) -> &[String] {
        &self.groups
    }
}

#[cfg(test)]
mod tests;
