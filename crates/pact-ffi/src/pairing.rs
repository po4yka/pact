// SPDX-License-Identifier: MPL-2.0

//! The comparison codes of a pairing in person (`docs/DESIGN.md` §5.4).
//!
//! The record is the FFI form of [`pact_protocol::comparison::ComparisonCode`].
//! Rust makes the groups, so both platforms show the same groups in the same
//! order. The UI numbers the groups from 1 and shows the position of the code
//! ("comparison 1 of 2"). No exported call returns the record yet: the
//! pairing transcript is a candidate (`docs/ARCHITECTURE.md` §6.2).

use pact_protocol::comparison::{ComparisonCode as CoreComparisonCode, ComparisonStep};

/// A full comparison code as groups of eight hexadecimal digits.
#[derive(Clone, Debug, PartialEq, Eq, Hash, uniffi::Record)]
pub struct ComparisonCode {
    /// The position of the code: 1 for the offer, 2 for the introduction.
    pub position: u8,
    /// The number of codes of a pairing: 2.
    pub total: u8,
    /// The groups in their order. The first group has the number 1.
    pub groups: Vec<String>,
}

impl From<&CoreComparisonCode> for ComparisonCode {
    fn from(code: &CoreComparisonCode) -> Self {
        Self {
            position: code.step().position(),
            total: ComparisonStep::TOTAL,
            groups: code.groups().to_vec(),
        }
    }
}

#[cfg(test)]
mod tests;
